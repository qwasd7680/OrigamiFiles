package com.origami.files.data

data class BrowserLocation(
    val currentPath: String,
    val inSelectionMode: Boolean = false,
    val searchActive: Boolean = false,
    val inSmbMode: Boolean = false,
    val smbPath: String = "",
    val activeZipPath: String? = null,
    val zipInnerPrefix: String = "",
    val hasZipReturnOrigin: Boolean = false,
    val openedFromHome: Boolean = false,
    val entryRootPath: String? = null,
)

sealed interface BrowserBackAction {
    data object ClearSelection : BrowserBackAction
    data object CloseSearch : BrowserBackAction
    data class NavigateSmbParent(val parentPath: String) : BrowserBackAction
    data class NavigateZipParent(val parentPrefix: String) : BrowserBackAction
    data object ExitZipToOrigin : BrowserBackAction
    data object ExitZipToBrowser : BrowserBackAction
    data class NavigateLocalParent(val parentPath: String) : BrowserBackAction
    data object ReturnToHome : BrowserBackAction
}

object BrowserNavigationPolicy {

    fun resolveBackAction(
        loc: BrowserLocation,
        primaryRoot: String,
        rootModeEnabled: Boolean,
    ): BrowserBackAction {
        if (loc.inSelectionMode) {
            return BrowserBackAction.ClearSelection
        }
        if (loc.searchActive) {
            return BrowserBackAction.CloseSearch
        }
        if (loc.inSmbMode) {
            val normalizedSmb = SmbPathUtils.normalize(loc.smbPath)
            return if (normalizedSmb.isNotEmpty()) {
                BrowserBackAction.NavigateSmbParent(SmbPathUtils.parentPath(normalizedSmb))
            } else {
                BrowserBackAction.ReturnToHome
            }
        }
        if (loc.activeZipPath != null) {
            if (loc.zipInnerPrefix.isNotEmpty()) {
                val trimmed = loc.zipInnerPrefix.trimEnd('/')
                val parent = if ('/' in trimmed) trimmed.substringBeforeLast('/') + "/" else ""
                return BrowserBackAction.NavigateZipParent(parent)
            }
            return if (loc.hasZipReturnOrigin) {
                BrowserBackAction.ExitZipToOrigin
            } else {
                BrowserBackAction.ExitZipToBrowser
            }
        }

        val currentNorm = StorageScanPruner.normalizePath(loc.currentPath)
        val primaryNorm = StorageScanPruner.normalizePath(primaryRoot)
        val entryNorm = loc.entryRootPath?.takeIf { it.isNotEmpty() }?.let(StorageScanPruner::normalizePath)

        if (currentNorm.isEmpty() || currentNorm == "/") {
            return BrowserBackAction.ReturnToHome
        }

        val parent = currentNorm.substringBeforeLast('/').ifEmpty { "/" }

        if (loc.openedFromHome && entryNorm != null) {
            if (currentNorm == entryNorm) {
                return BrowserBackAction.ReturnToHome
            }
            if (entryNorm != "/" && parent != entryNorm && !parent.startsWith("$entryNorm/")) {
                return BrowserBackAction.ReturnToHome
            }
            return if (
                rootModeEnabled ||
                parent == primaryNorm ||
                parent.startsWith("$primaryNorm/") ||
                parent == entryNorm ||
                parent.startsWith("$entryNorm/")
            ) {
                BrowserBackAction.NavigateLocalParent(parent)
            } else {
                BrowserBackAction.ReturnToHome
            }
        }

        if (entryNorm != null && currentNorm == entryNorm) {
            return BrowserBackAction.ReturnToHome
        }
        if (entryNorm == null && currentNorm == primaryNorm) {
            return BrowserBackAction.ReturnToHome
        }
        return when {
            rootModeEnabled -> BrowserBackAction.NavigateLocalParent(parent)
            parent == primaryNorm || parent.startsWith("$primaryNorm/") -> BrowserBackAction.NavigateLocalParent(parent)
            entryNorm != null && (parent == entryNorm || parent.startsWith("$entryNorm/")) -> BrowserBackAction.NavigateLocalParent(parent)
            else -> BrowserBackAction.ReturnToHome
        }
    }

    fun isAtReturnToHomeRoot(
        loc: BrowserLocation,
        primaryRoot: String,
        rootModeEnabled: Boolean = false,
    ): Boolean {
        if (!loc.openedFromHome && !loc.hasZipReturnOrigin) return false
        if (loc.inSelectionMode || loc.searchActive) return false
        return when (resolveBackAction(loc, primaryRoot, rootModeEnabled)) {
            BrowserBackAction.ReturnToHome, BrowserBackAction.ExitZipToOrigin -> true
            else -> false
        }
    }
}
