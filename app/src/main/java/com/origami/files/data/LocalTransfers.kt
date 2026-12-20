package com.origami.files.data

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal fun validLeaf(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it == '\u0000' }

internal fun requireOutside(source: File, destination: File) {
    require(!destination.canonicalFile.toPath().startsWith(source.canonicalFile.toPath())) {
        "不能将文件夹复制或移动到自身或子目录"
    }
}

/** Stage on the target volume. Only remove output owned by this task. */
internal class StagedOutput(val desired: File) : AutoCloseable {
    private val parent = requireNotNull(desired.absoluteFile.parentFile)
    init {
        require(validLeaf(desired.name)) { "无效文件名" }
        check(parent.isDirectory || parent.mkdirs() || parent.isDirectory) { "无法创建目标目录" }
    }
    private val staging = Files.createTempDirectory(parent.toPath(), ".origami-").toFile()
    val file = File(staging, "payload")

    fun publish(): File = synchronized(lock) {
        val target = availableName(parent, desired.name)
        Files.move(file.toPath(), target.toPath())
        target
    }

    override fun close() {
        if (file.exists()) file.deleteRecursively()
        staging.delete()
    }

    companion object {
        private val lock = Any()

        private fun availableName(parent: File, name: String): File {
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            var target = File(parent, name)
            var index = 1
            while (Files.exists(target.toPath(), NOFOLLOW_LINKS)) {
                target = File(parent, name.take(dot) + " ($index)" + name.drop(dot))
                index++
            }
            return target
        }

        fun tryRename(src: File, parent: File): Boolean = synchronized(lock) {
            src.renameTo(availableName(parent, src.name))
        }
    }
}

internal class LocalTransfers(
    private val checkpoint: () -> Unit,
    private val onTotal: (Long) -> Unit,
    private val onBytes: (Long) -> Unit,
) {
    private val buffer = ByteArray(64 * 1024)

    private data class Entry(val file: File, val directory: Boolean, val size: Long, val modified: Long) {
        fun verify() {
            check(!Files.isSymbolicLink(file.toPath()) &&
                (if (directory) file.isDirectory else file.isFile && file.length() == size) &&
                file.lastModified() == modified) { "源文件已变化：${file.name}" }
        }
    }

    private fun plan(paths: List<String>, parent: File): List<List<Entry>> {
        val sources = paths.map { File(it).absoluteFile }
        sources.forEach { checkpoint(); requireOutside(it, parent) }
        val trees = sources.map { src ->
            src.walkTopDown().onEnter {
                checkpoint()
                check(!Files.isSymbolicLink(it.toPath())) { "不支持递归处理符号链接" }
                true
            }.onFail { _, e -> throw e }.map {
                checkpoint()
                check(!Files.isSymbolicLink(it.toPath()) && (it.isDirectory || it.isFile)) {
                    "文件不可读或不受支持：${it.name}"
                }
                val dir = it.isDirectory
                Entry(it, dir, if (dir) 0L else it.length(), it.lastModified())
            }.toList().also { check(it.isNotEmpty()) { "源文件不存在：${src.name}" } }
        }
        onTotal(trees.sumOf { tree -> tree.sumOf { it.size } })
        return trees
    }

    private fun transfer(input: InputStream, output: OutputStream, size: Long, crc: Long = -1) {
        val checksum = if (crc >= 0) CRC32() else null
        var bytes = 0L
        while (true) {
            checkpoint()
            val n = input.read(buffer)
            if (n < 0) break
            bytes += n
            check(size < 0 || bytes <= size) { "文件长度不符" }
            output.write(buffer, 0, n)
            checksum?.update(buffer, 0, n)
            onBytes(n.toLong())
        }
        check(size < 0 || bytes == size) { "文件未完整读取" }
        check(checksum == null || checksum.value == crc) { "压缩包校验失败" }
    }

    fun copyOrMove(paths: List<String>, parent: File, move: Boolean, allowRename: Boolean = true) {
        for (tree in plan(paths, parent)) {
            checkpoint()
            val src = tree.first().file
            if (move && src.parentFile?.canonicalFile == parent.canonicalFile) {
                onBytes(tree.sumOf { it.size })
                continue
            }
            if (move && allowRename && StagedOutput.tryRename(src, parent)) {
                onBytes(tree.sumOf { it.size })
                continue
            }
            StagedOutput(File(parent, src.name)).use { stage ->
                for (entry in tree) {
                    checkpoint()
                    val out = if (entry.file == src) stage.file else stage.file.resolve(entry.file.relativeTo(src))
                    if (entry.directory) {
                        check(out.mkdir()) { "无法创建目录：${entry.file.name}" }
                    } else {
                        check(out.createNewFile()) { "目标文件重名" }
                        entry.file.inputStream().use { input ->
                            out.outputStream().buffered().use { transfer(input, it, entry.size) }
                        }
                        check(out.length() == entry.size) { "写入不完整" }
                    }
                }
                tree.forEach { checkpoint(); it.verify() }
                checkpoint()
                stage.publish()
                if (move) {
                    // Delete only copied entries, never newly arrived children.
                    for (entry in tree.asReversed()) {
                        if (!entry.directory) entry.verify()
                        check(entry.file.delete()) { "已复制，源文件未完全删除：${entry.file.name}" }
                    }
                }
            }
        }
    }

    fun compress(paths: List<String>, output: File): File {
        val trees = plan(paths, requireNotNull(output.absoluteFile.parentFile))
        return StagedOutput(output).use { stage ->
            ZipOutputStream(stage.file.outputStream().buffered()).use { zip ->
                for (tree in trees) {
                    val base = requireNotNull(tree.first().file.parentFile)
                    for (entry in tree) {
                        checkpoint()
                        entry.verify()
                        val name = entry.file.relativeTo(base).invariantSeparatorsPath
                        zip.putNextEntry(ZipEntry(if (entry.directory) "$name/" else name))
                        if (!entry.directory) {
                            entry.file.inputStream().use { transfer(it, zip, entry.size) }
                            entry.verify()
                        }
                        zip.closeEntry()
                    }
                }
            }
            checkpoint()
            stage.publish()
        }
    }

    fun extract(source: File, destination: File): File = StagedOutput(destination).use { stage ->
        check(stage.file.mkdir()) { "无法创建解压目录" }
        val base = stage.file.canonicalFile.toPath()
        ZipFile(source).use { zip ->
            onTotal(zip.entries().asSequence().sumOf { checkpoint(); it.size.coerceAtLeast(0L) })
            for (entry in zip.entries()) {
                checkpoint()
                val name = entry.name.replace('\\', '/')
                val path = base.resolve(name).normalize()
                require(!name.startsWith('/') && path != base && path.startsWith(base) &&
                    ".." !in name.split('/') && path.toFile().canonicalFile.toPath().startsWith(base)) {
                    "压缩包包含无效路径"
                }
                if (entry.isDirectory) {
                    Files.createDirectories(path)
                } else {
                    Files.createDirectories(path.parent)
                    Files.createFile(path)
                    zip.getInputStream(entry).use { input ->
                        path.toFile().outputStream().buffered().use { transfer(input, it, entry.size, entry.crc) }
                    }
                }
            }
        }
        checkpoint()
        stage.publish()
    }
}
