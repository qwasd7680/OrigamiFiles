package com.origami.files.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.origami.files.R
import com.origami.files.data.install.InstallAccess
import com.origami.files.data.install.InstallMethod
import com.origami.files.data.install.InstallerAuthorization
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun InstallMethodDialog(
    selected: InstallMethod,
    onSelect: (InstallMethod) -> Unit,
    onDismiss: () -> Unit,
    obbOnly: Boolean = false,
) {
    val methods = InstallMethod.entries.filter { !obbOnly || it != InstallMethod.DHIZUKU }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val status = remember { mutableStateMapOf<InstallMethod, InstallAccess>() }
    var pending by remember { mutableStateOf<InstallMethod?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            methods.forEach { status[it] = InstallerAuthorization.status(context, it) }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Card,
        title = { Text(stringResource(if (obbOnly) R.string.installer_obb_choose else R.string.installer_method)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                methods.forEach { method ->
                    val description = when {
                        obbOnly && method == InstallMethod.SYSTEM -> R.string.installer_obb_local_desc
                        method == InstallMethod.SYSTEM -> method.description
                        obbOnly && status[method] == InstallAccess.REQUEST -> R.string.installer_obb_auth
                        status[method] == InstallAccess.GRANTED -> R.string.installer_granted
                        method == InstallMethod.ROOT -> method.description
                        status[method] == InstallAccess.REQUEST -> R.string.installer_request
                        else -> method.description
                    }
                    PrismListRow(
                        title = stringResource(
                            if (obbOnly && method == InstallMethod.SYSTEM) R.string.installer_obb_local else method.label,
                        ),
                        subtitle = stringResource(description),
                        subtitleMaxLines = 4,
                        trailing = {
                            if (pending == method) LoadingIndicator()
                            else if (method == selected) {
                                Icon(Icons.Rounded.Check, stringResource(R.string.common_selected), tint = AppTheme.colorScheme.primary)
                            }
                        },
                        onClick = {
                            if (pending == null) {
                                error = null
                                pending = method
                                scope.launch {
                                    try {
                                        InstallerAuthorization.authorize(context, method)
                                        onSelect(method)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        error = e.message
                                    } finally {
                                        pending = null
                                    }
                                }
                            }
                        },
                    )
                }
                error?.let { Text(it, color = AppTheme.status.destructive) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
