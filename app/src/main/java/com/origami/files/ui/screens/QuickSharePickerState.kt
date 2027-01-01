package com.origami.files.ui.screens

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.origami.files.data.AppPreferences
import com.origami.files.data.FileItem
import com.origami.files.data.StorageRepository
import com.origami.files.data.nearby.MAX_SHARE_FILES
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Lives only while the Quick Share picker is open. Never mutates the Files tab. */
@Stable
internal class QuickSharePickerState(roots: List<File>, initial: File?) {
    var roots by mutableStateOf(roots)
        private set
    val scroll = BrowserScrollMemory()
    var directory by mutableStateOf(initial?.takeIf { rootOf(it) != null } ?: roots.first())
        private set
    val root: File get() = requireNotNull(rootOf(directory))
    var query by mutableStateOf<String?>(null)
    var reviewing by mutableStateOf(false)
    var selected by mutableStateOf<Map<String, FileItem>>(emptyMap())
        private set
    var limitReached by mutableStateOf(false)
        private set

    fun rootOf(file: File): File? {
        if (!file.isAbsolute || file.normalize() != file) return null
        return roots.firstOrNull { file.startsWith(it) }
    }

    fun updateRoots(available: List<File>) {
        val primaryChanged = roots.first() != available.first()
        roots = available
        selected = selected.filterKeys { rootOf(File(it)) != null }
        if (primaryChanged || rootOf(directory) == null) navigate(available.first())
        if (selected.isEmpty()) reviewing = false
    }

    fun navigate(folder: File) {
        if (rootOf(folder) == null) return
        directory = folder
        query = null
        reviewing = false
        limitReached = false
    }

    /** Returns false only when Back should return to the Quick Share home sheet. */
    fun back(): Boolean {
        when {
            reviewing -> reviewing = false
            query != null -> query = null
            directory != root -> navigate(requireNotNull(directory.parentFile))
            else -> return false
        }
        limitReached = false
        return true
    }

    fun toggle(items: List<FileItem>) {
        if (items.size > MAX_SHARE_FILES) {
            limitReached = true
            return
        }
        if (items.isEmpty() || items.any { !it.canShareNearby || rootOf(File(it.path)) == null }) return
        val remove = items.all { it.path in selected }
        val next = LinkedHashMap(selected)
        for (file in items) {
            if (remove) next.remove(file.path) else next[file.path] = file
            if (next.size > MAX_SHARE_FILES) {
                limitReached = true
                return
            }
        }
        selected = next
        limitReached = false
        if (next.isEmpty()) reviewing = false
    }
}

/** Only walk accessible local directories. No ROOT fallback or archive expansion. */
internal fun File.isShareDirectoryUnder(root: File): Boolean {
    if (!isAbsolute || normalize() != this || !startsWith(root)) return false
    var folder = this
    while (folder != root) {
        if (Files.isSymbolicLink(folder.toPath())) return false
        folder = folder.parentFile ?: return false
    }
    return Files.isDirectory(toPath(), NOFOLLOW_LINKS) && canRead()
}

internal suspend fun StorageRepository.shareFolder(
    root: File,
    directory: File,
    prefs: AppPreferences,
): List<FileItem> = withContext(Dispatchers.IO) {
    check(directory.isShareDirectoryUnder(root))
    val entries = listDirectory(
        directory.path, prefs.showHiddenFiles, prefs.sortField, prefs.sortAscending, prefs.smartNumericSort,
    ).getOrThrow()
    val context = currentCoroutineContext()
    entries.filter { item ->
        context.ensureActive()
        val file = File(item.path)
        if (item.isDirectory) !Files.isSymbolicLink(file.toPath())
        else item.canShareNearby && Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.canRead()
    }
}
