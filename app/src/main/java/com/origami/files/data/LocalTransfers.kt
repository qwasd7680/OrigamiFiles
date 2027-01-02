package com.origami.files.data

import com.origami.files.R
import com.origami.files.data.archive.ArchiveFormat
import com.origami.files.data.archive.ArchiveSource
import com.origami.files.data.archive.extractArchive
import com.origami.files.data.archive.writeArchive
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** Android exposes a device/inode key. Providers without it can reuse timestamps after replacement. */
internal fun BasicFileAttributes.fileIdentity(file: File): Any {
    fileKey()?.let { return it }
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(file.toPath(), NOFOLLOW_LINKS).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return creationTime() to digest.digest().toList()
}

internal fun validLeaf(name: String): Boolean =
    name.isNotBlank() &&
        name != "." &&
        name != ".." &&
        name.none { it == '/' || it == '\\' || it == '\u0000' || it == '\r' || it == '\n' }

/** Default walkFileTree options never descend through a directory link. */
internal fun deleteTreeNoFollow(file: File) {
    val root = file.toPath()
    if (Files.notExists(root, NOFOLLOW_LINKS)) return
    Files.walkFileTree(
        root,
        object : SimpleFileVisitor<Path>() {
            override fun visitFile(path: Path, attrs: BasicFileAttributes) =
                FileVisitResult.CONTINUE.also { Files.delete(path) }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        },
    )
}

internal fun zipDisplayPath(raw: String) = raw.replace('\\', '/').trimStart('/')

internal fun requireOutside(source: File, destination: File) =
    require(!destination.canonicalFile.toPath().startsWith(source.canonicalFile.toPath())) {
        AppStrings.get(R.string.err_copy_into_self)
    }

internal fun availableName(name: String, exists: (String) -> Boolean): String {
    val extension = if (FileCategory.isApk1FileName(name)) "apk.1" else ArchiveFormat.suffixOf(name)
    val dot = (name.length - extension.length - 1).takeIf { it > 0 && name[it] == '.' } ?: name.length
    var candidate = name
    var index = 1
    while (exists(candidate)) {
        candidate = name.take(dot) + " (${index++})" + name.drop(dot)
    }
    return candidate
}

/** Stage on the target volume. Only remove output owned by this task. */
internal class StagedOutput(val desired: File) : AutoCloseable {
    private val parent = requireNotNull(desired.absoluteFile.parentFile)

    init {
        require(validLeaf(desired.name)) { AppStrings.get(R.string.err_invalid_filename) }
        check(parent.isDirectory || parent.mkdirs() || parent.isDirectory) {
            AppStrings.get(R.string.err_cannot_create_dest_dir)
        }
    }

    private val staging = Files.createTempDirectory(parent.toPath(), ".origami-").toFile()
    val file = File(staging, "payload")

    fun publish(): File = synchronized(lock) {
        availableName(parent, desired.name).also { Files.move(file.toPath(), it.toPath()) }
    }

    override fun close() {
        runCatching { deleteTreeNoFollow(file) }
        staging.delete()
    }

    companion object {
        private val lock = Any()

        private fun availableName(parent: File, name: String) =
            File(parent, availableName(name) { Files.exists(File(parent, it).toPath(), NOFOLLOW_LINKS) })

        fun tryRename(src: File, parent: File): File? =
            synchronized(lock) { availableName(parent, src.name).takeIf { src.renameTo(it) } }
    }
}

internal class LocalTransfers(
    private val checkpoint: () -> Unit,
    private val onTotal: (Long) -> Unit,
    private val onBytes: (Long) -> Unit,
) {
    private val buffer = ByteArray(64 * 1024)

    private data class Entry(
        val file: File,
        val directory: Boolean,
        val size: Long,
        val modified: Long,
    ) {
        fun verify() = check(
            !Files.isSymbolicLink(file.toPath()) &&
                (if (directory) file.isDirectory else file.isFile && file.length() == size) &&
                file.lastModified() == modified,
        ) {
            AppStrings.get(R.string.err_source_changed, file.name)
        }
    }

    private fun plan(paths: List<String>, parent: File): List<List<Entry>> {
        val sources = paths.map { File(it).absoluteFile }.onEach {
            checkpoint()
            requireOutside(it, parent)
        }
        val trees = sources.map { src ->
            src.walkTopDown()
                .onEnter {
                    checkpoint()
                    check(!Files.isSymbolicLink(it.toPath())) {
                        AppStrings.get(R.string.err_no_symlink_recurse)
                    }
                    true
                }
                .onFail { _, e -> throw e }
                .map {
                    checkpoint()
                    check(!Files.isSymbolicLink(it.toPath()) && (it.isDirectory || it.isFile)) {
                        AppStrings.get(R.string.err_file_unreadable, it.name)
                    }
                    Entry(
                        file = it,
                        directory = it.isDirectory,
                        size = if (it.isDirectory) 0L else it.length(),
                        modified = it.lastModified(),
                    )
                }
                .toList()
                .also { check(it.isNotEmpty()) { AppStrings.get(R.string.err_source_missing, src.name) } }
        }
        onTotal(trees.sumOf { t -> t.sumOf { it.size } })
        return trees
    }

    private fun transfer(
        input: InputStream,
        output: OutputStream,
        size: Long,
    ) {
        var bytes = 0L
        while (true) {
            checkpoint()
            val n = input.read(buffer)
            if (n < 0) break
            bytes += n
            check(size < 0 || bytes <= size) {
                AppStrings.get(R.string.err_file_size_mismatch)
            }
            output.write(buffer, 0, n)
            onBytes(n.toLong())
        }
        check(size < 0 || bytes == size) { AppStrings.get(R.string.err_file_incomplete_read) }
    }

    /** Use the path chosen at publication, including any collision suffix. */
    fun copyOrMove(paths: List<String>, parent: File, move: Boolean, allowRename: Boolean = true): List<File> {
        val published = mutableListOf<File>()
        for (tree in plan(paths, parent)) {
            checkpoint()
            val src = tree.first().file
            val sameDir = src.parentFile?.canonicalFile == parent.canonicalFile
            val renamed = if (move && !sameDir && allowRename) StagedOutput.tryRename(src, parent) else null
            if (move && (sameDir || renamed != null)) {
                if (renamed != null) published.add(renamed)
                onBytes(tree.sumOf { it.size })
                continue
            }
            StagedOutput(File(parent, src.name)).use { stage ->
                for (entry in tree) {
                    checkpoint()
                    val out = if (entry.file == src) stage.file else stage.file.resolve(entry.file.relativeTo(src))
                    if (entry.directory) {
                        check(out.mkdir()) { AppStrings.get(R.string.err_cannot_create_dir, entry.file.name) }
                    } else {
                        check(out.createNewFile()) { AppStrings.get(R.string.err_dest_name_exists) }
                        entry.file.inputStream().use { inp ->
                            out.outputStream().buffered().use { transfer(inp, it, entry.size) }
                        }
                        check(out.length() == entry.size) { AppStrings.get(R.string.err_incomplete_write) }
                    }
                }
                tree.forEach {
                    checkpoint()
                    it.verify()
                }
                checkpoint()
                published.add(stage.publish())
                if (move) {
                    for (entry in tree.asReversed()) {
                        if (!entry.directory) entry.verify()
                        check(entry.file.delete()) {
                            AppStrings.get(R.string.err_copied_delete_failed, entry.file.name)
                        }
                    }
                }
            }
        }
        return published
    }

    fun compress(paths: List<String>, output: File): File {
        val trees = plan(paths, requireNotNull(output.absoluteFile.parentFile))
        return StagedOutput(output).use { stage ->
            val format = requireNotNull(ArchiveFormat.fromName(output.name))
            writeArchive(stage.file, format) { writer ->
                for (tree in trees) {
                    val base = requireNotNull(tree.first().file.parentFile)
                    for (entry in tree) {
                        checkpoint()
                        entry.verify()
                        val name = entry.file.relativeTo(base).invariantSeparatorsPath
                        writer.add(if (entry.directory) "$name/" else name, entry.file) { archive ->
                            if (!entry.directory) {
                                entry.file.inputStream().use { transfer(it, archive, entry.size) }
                                entry.verify()
                            }
                        }
                    }
                }
            }
            checkpoint()
            stage.publish()
        }
    }

    fun extract(
        source: File,
        destination: File,
        maxTotalBytes: Long = Long.MAX_VALUE,
        sync: Boolean = false,
        password: String? = null,
    ): File = extractArchive(ArchiveSource.capture(source), destination, maxTotalBytes, checkpoint, onTotal, onBytes, sync, password)

    fun extract(source: ArchiveSource, deleteAfter: Boolean, password: String?): File =
        extractArchive(source, source.destination, Long.MAX_VALUE, checkpoint, onTotal, onBytes, deleteAfter, password)
}
