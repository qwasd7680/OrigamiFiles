package com.origami.files.data.archive

import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.PreviewCache
import com.origami.files.data.RemoteEndpoint
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.validLeaf
import com.origami.files.i18n.AppStrings
import java.io.File
import java.nio.channels.SeekableByteChannel
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class ArchivePreviewInput(
    val file: File,
    val openChannel: (() -> SeekableByteChannel)? = null,
)

/** One browsing session. Keep metadata, never an open share, between folder visits. */
class RemoteArchive internal constructor(
    val item: FileItem,
    directory: List<FileItem>? = null,
    private val resolve: () -> RemoteEndpoint?,
) {
    private val format = requireNotNull(ArchiveFormat.fromName(item.name))
    private val session by lazy { UUID.randomUUID().toString() }
    private val volumeLock = Mutex()
    private var initialDirectory = directory?.takeIf { format.looksForVolumes(item.name) }
    private var volumes: List<FileItem>? = null
    @Volatile internal var stagedContainer: File? = null
        private set

    private fun resolveEndpoint(): RemoteEndpoint = resolve()?.takeIf {
        it.config.id == item.smbConnectionId && it.config.cacheSource == item.remoteSource
    } ?: error(AppStrings.get(R.string.banner_remote_expired))

    /** A manual refresh or retry must also refresh the file's length and modification time. */
    internal suspend fun refreshed(): RemoteArchive {
        val path = requireNotNull(item.smbRelativePath)
        val directory = resolveEndpoint().children(SmbPathUtils.parentPath(path))
        val current = directory.firstOrNull {
            !it.isDirectory && it.smbRelativePath == path && it.remoteSource == item.remoteSource
        } ?: error(AppStrings.get(R.string.err_target_missing))
        return RemoteArchive(current, directory, resolve)
    }

    private suspend fun parts(endpoint: RemoteEndpoint, path: String): List<FileItem> {
        if (!format.looksForVolumes(item.name)) return listOf(item)
        return volumeLock.withLock {
            volumes?.let { return@withLock it }
            val parent = SmbPathUtils.parentPath(path)
            // Most opens come from a folder we have already listed. A second round trip
            // for every .rar would delay both single archives and native split sets.
            val siblings = initialDirectory?.takeIf { listing -> listing.any { it.path == item.path } }
                ?: endpoint.children(parent)
            initialDirectory = null
            val names = archiveVolumeNames(item.name, siblings.asSequence().map { it.name })
            val byName = siblings.associateBy { it.name }
            names.map { name ->
                val part = byName.getValue(name)
                check(!part.isDirectory && !part.isSymbolicLink && validLeaf(name) &&
                    part.remoteSource == item.remoteSource && part.smbConnectionId == item.smbConnectionId &&
                    part.smbRelativePath == SmbPathUtils.childPath(parent, name)
                ) { AppStrings.get(R.string.archive_invalid_volumes) }
                part
            }.also { volumes = it }
        }
    }

    internal suspend fun input(cache: PreviewCache): ArchivePreviewInput {
        val endpoint = resolveEndpoint()
        val cfg = endpoint.config
        val path = item.smbRelativePath ?: error(AppStrings.get(R.string.banner_remote_expired))
        require(validLeaf(item.name)) { AppStrings.get(R.string.err_invalid_zip_entry_name) }
        val parts = parts(endpoint, path)
        val version = if (parts.size == 1 && !format.split && item.sizeBytes > 0 && item.lastModifiedMs > 0) "" else session
        val target = cache.target(
            "archive:$version:${cfg.cacheSource}", path, item.name, item.sizeBytes, item.lastModifiedMs,
        )
        val ctx = currentCoroutineContext()
        val seekable = format.container == Container.ZIP || format.container == Container.SEVEN_Z ||
            format.container == Container.RAR
        if (format.split || parts.size > 1 || (cfg.protocol == RemoteProtocol.SMB && seekable)) {
            // Use the versioned name for cache identity and format detection only.
            // The reader obtains the bytes from a fresh handle, even for multi-volume ZIPs.
            return ArchivePreviewInput(target) {
                openVolumeChannels(item.name, parts) { part ->
                    RemoteArchiveChannel(part.sizeBytes, { ctx.ensureActive() }) {
                        resolveEndpoint().repo.openRandomAccessProbe(cfg.id, requireNotNull(part.smbRelativePath))
                    }
                }
            }
        }

        // Sequential codecs must scan the input to list files. Stage once so navigating
        // and previewing more entries doesn't fetch the entire stream again.
        stagedContainer = target
        val file = cache.find(target, item.sizeBytes) ?: cache.load(target, item.sizeBytes) { temp ->
            endpoint.repo.downloadToLocal(cfg, path, temp).getOrThrow()
        }
        return ArchivePreviewInput(file)
    }
}
