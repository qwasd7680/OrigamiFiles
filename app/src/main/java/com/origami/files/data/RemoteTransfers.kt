package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import kotlinx.coroutines.*
import java.io.*
import java.nio.file.Files
import java.util.UUID

internal class RemoteEndpoint(val config: SmbConnectionConfig, val repo: RemoteFileRepository) {
    fun uri(path: String) = SmbPathUtils.displayUri(config.protocol, config.id, path)
    suspend fun children(path: String) = repo.listDirectory(config, path, true, SortField.NAME, true, false).getOrThrow()
}

/** Exactly one or both endpoints are remote. All paths sent to a repository are share-relative. */
internal class RemoteTransfers(
    private val source: RemoteEndpoint?,
    private val target: RemoteEndpoint?,
    private val checkpoint: () -> Unit,
    private val onTotal: (Long) -> Unit,
    private val onBytes: (Long) -> Unit,
    private val openDocument: ((FileItem) -> InputStream)? = null,
) {
    private val buffer = ByteArray(256 * 1024)
    private data class Entry(val item: FileItem, val suffix: String)
    private val FileItem.remotePath get() = requireNotNull(smbRelativePath)

    suspend fun paste(items: List<FileItem>, destination: String, move: Boolean) {
        require(source != null || target != null)
        require(openDocument == null || (source == null && !move && items.none { it.isDirectory }))
        val nativeMove = move && source != null && source.config.cacheSource == target?.config?.cacheSource
        val trees = items.map { root -> checkOutsideSource(root, destination); mutableListOf<Entry>().also { plan(root, "", it, nativeMove, 0) } }
        onTotal(trees.sumOf { t -> t.sumOf { it.item.sizeBytes } })
        val taken = mutableSetOf<String>()
        target?.children(destination)?.mapTo(taken) { it.name.lowercase() }
        for (tree in trees) {
            checkpoint()
            val root = tree.first().item
            if (target == null) download(tree, File(destination, root.name))
            else {
                if (nativeMove && SmbPathUtils.parentPath(root.remotePath) == destination) { onBytes(root.sizeBytes); continue }
                val name = availableName(root.name) { it.lowercase() in taken }
                val finalPath = SmbPathUtils.childPath(destination, name)
                if (nativeMove) {
                    verifySource(tree); checkpoint()
                    target.repo.move(target.config, root.remotePath, finalPath, root.isDirectory).getOrThrow()
                    onBytes(root.sizeBytes)
                } else upload(tree, destination, finalPath, move)
                taken.add(name.lowercase())
            }
            if (move && !nativeMove) removeOriginals(tree)
        }
    }

    private fun checkOutsideSource(root: FileItem, destination: String) {
        if (source == null || target == null || !root.isDirectory) return
        val a = source.config; val b = target.config
        if (a.protocol != b.protocol || !a.host.equals(b.host, true) || a.port != b.port) return
        val src = SmbPathUtils.normalize("${a.shareName}/${root.remotePath}")
        val dst = SmbPathUtils.normalize("${b.shareName}/$destination")
        require(!dst.equals(src, true) && !dst.startsWith("$src/", true)) { AppStrings.get(R.string.err_copy_into_self) }
    }

    private suspend fun plan(item: FileItem, suffix: String, entries: MutableList<Entry>, native: Boolean, depth: Int) {
        checkpoint()
        require(depth <= 128) { AppStrings.get(R.string.err_transfer_depth) }
        require(validLeaf(item.name) && item.name == item.name.trim()) { AppStrings.get(R.string.err_invalid_filename) }
        require(!item.isSymbolicLink) { AppStrings.get(R.string.err_no_symlink_recurse) }
        when {
            openDocument != null -> require(!item.isRemoteSmb && item.sizeBytes >= 0)
            source == null -> { require(!item.isRemoteSmb && File(item.path).isAbsolute && File(item.path).name == item.name); verifyLocal(item) }
            else -> require(item.isRemoteSmb && item.remoteSource == source.config.cacheSource &&
                item.remotePath.substringAfterLast('/') == item.name && source.uri(item.remotePath) == item.path)
        }
        entries.add(Entry(item, suffix))
        if (!item.isDirectory || native) return
        val children = if (source == null) {
            (File(item.path).listFiles() ?: error(AppStrings.get(R.string.err_file_unreadable, item.name))).map { f ->
                FileItem(f.path, f.name, f.isDirectory, if (f.isDirectory) 0L else f.length(), f.lastModified())
            }
        } else source.children(item.remotePath)
        for (child in children) {
            if (source != null) require(child.remotePath == SmbPathUtils.childPath(item.remotePath, child.name))
            plan(child, "$suffix/${child.name}", entries, native, depth + 1)
        }
    }

    private fun verifyLocal(item: FileItem) {
        val f = File(item.path)
        check(!Files.isSymbolicLink(f.toPath())) { AppStrings.get(R.string.err_no_symlink_recurse) }
        check((if (item.isDirectory) f.isDirectory else f.isFile && f.length() == item.sizeBytes) && f.lastModified() == item.lastModifiedMs) {
            AppStrings.get(R.string.err_source_changed, item.name)
        }
    }

    private suspend fun verifySource(tree: List<Entry>) {
        if (openDocument != null) return
        if (source == null) { tree.forEach { checkpoint(); verifyLocal(it.item) }; return }
        for ((parent, entries) in tree.groupBy { SmbPathUtils.parentPath(it.item.remotePath) }) {
            checkpoint()
            val actual = source.children(parent).associateBy { it.name }
            for ((item) in entries) {
                val cur = actual[item.name]
                check(cur != null && !cur.isSymbolicLink && cur.isDirectory == item.isDirectory &&
                    cur.sizeBytes == item.sizeBytes && cur.lastModifiedMs == item.lastModifiedMs) { AppStrings.get(R.string.err_source_changed, item.name) }
            }
        }
    }

    private suspend fun download(tree: List<Entry>, desired: File) {
        val from = requireNotNull(source)
        StagedOutput(desired).use { stage ->
            for ((item, suffix) in tree) {
                checkpoint()
                val out = File(stage.file.path + suffix)
                if (item.isDirectory) check(out.mkdir()) { AppStrings.get(R.string.err_cannot_create_dir, item.name) }
                else {
                    check(out.createNewFile()) { AppStrings.get(R.string.err_dest_name_exists) }
                    from.repo.downloadToLocal(from.config, item.remotePath, out, onBytes).getOrThrow()
                    check(out.length() == item.sizeBytes) { AppStrings.get(R.string.err_file_size_mismatch) }
                }
            }
            verifySource(tree); checkpoint(); stage.publish()
        }
    }

    private suspend fun upload(tree: List<Entry>, parent: String, finalPath: String, move: Boolean) {
        val to = requireNotNull(target)
        val directory = tree.first().item.isDirectory
        val stage = SmbPathUtils.childPath(parent, ".origami-${UUID.randomUUID()}")
        var owned = false
        try {
            for ((item, suffix) in tree) {
                checkpoint()
                val path = stage + suffix
                if (item.isDirectory) {
                    to.repo.createFolder(to.config, SmbPathUtils.parentPath(path), path.substringAfterLast('/')).getOrThrow(); owned = true
                } else {
                    var reported = 0L
                    to.repo.upload(to.config, path, item.sizeBytes) { output ->
                        owned = true
                        writeFile(item, output) { count ->
                            if (count > reported) onBytes(count - reported)
                            reported = maxOf(reported, count)
                        }
                    }.getOrThrow()
                }
            }
            verifySource(tree); verifyDestination(to, tree, stage); checkpoint()
            to.repo.move(to.config, stage, finalPath, directory).getOrThrow()
            if (move) verifyDestination(to, tree, finalPath)
            owned = false
        } finally {
            if (owned) withContext(NonCancellable) { catchingUnlessCancelled { to.repo.delete(to.config, stage, directory) } }
        }
    }

    private suspend fun verifyDestination(to: RemoteEndpoint, tree: List<Entry>, root: String) {
        for ((dir, entries) in tree.groupBy { SmbPathUtils.parentPath(root + it.suffix) }) {
            checkpoint()
            val actual = to.children(dir).associateBy { it.name }
            for ((item, suffix) in entries) {
                val w = actual[(root + suffix).substringAfterLast('/')]
                check(w != null && w.isDirectory == item.isDirectory && !w.isSymbolicLink && w.sizeBytes == item.sizeBytes) {
                    AppStrings.get(R.string.err_incomplete_write)
                }
            }
        }
    }

    private fun writeFile(item: FileItem, output: OutputStream, report: (Long) -> Unit) {
        var count = 0L
        fun pump(read: (ByteArray, Int, Int) -> Int) {
            while (true) {
                checkpoint()
                val n = read(buffer, 0, buffer.size); if (n < 0) break
                count += n
                check(n > 0 && count <= item.sizeBytes) { AppStrings.get(R.string.err_file_size_mismatch) }
                output.write(buffer, 0, n); report(count)
            }
            check(count == item.sizeBytes) { AppStrings.get(R.string.err_file_incomplete_read) }
        }
        when {
            openDocument != null -> openDocument.invoke(item).use { pump(it::read) }
            source == null -> { verifyLocal(item); File(item.path).inputStream().use { pump(it::read) } }
            else -> source.repo.openTransferStream(source.config, item.remotePath).use { pump(it::read) }
        }
    }

    private suspend fun removeOriginals(tree: List<Entry>) {
        verifySource(tree)
        for ((item) in tree.asReversed()) {
            checkpoint()
            val removed = if (source == null) {
                if (!item.isDirectory) verifyLocal(item)
                File(item.path).delete()
            } else source.repo.delete(source.config, item.remotePath, item.isDirectory, recursive = false).isSuccess
            check(removed) { AppStrings.get(R.string.err_copied_delete_failed, item.name) }
        }
    }
}
