package com.origami.files.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.archive.ArchiveFormat
import com.origami.files.data.archive.ArchivePasswordRequired
import com.origami.files.data.archive.ExtractionPlan
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.data.validLeaf
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme

@Composable
internal fun CompressArchiveDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    val initial = stringResource(R.string.browser_default_zip_name)
    var name by remember { mutableStateOf(initial) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var menu by remember { mutableStateOf(false) }
    val writable = ArchiveFormat.writable
    val output = format.outputName(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Card,
        title = { ArchiveTitle(stringResource(R.string.browser_compress_title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        ArchiveFormat.fromName(it.trim())?.takeIf(writable::contains)?.let { f -> format = f }
                    },
                    label = { Text(stringResource(R.string.browser_compress_placeholder)) },
                    singleLine = true,
                    shape = AppShapes.Md,
                    modifier = Modifier.fillMaxWidth(),
                )
                Box {
                    OutlinedButton(
                        onClick = { menu = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = AppShapes.Md,
                    ) {
                        Text(stringResource(R.string.archive_format), Modifier.weight(1f))
                        Text(format.label)
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = AppShapes.Md) {
                        for (option in writable) {
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = {
                                    val value = name.trim()
                                    val base = if (ArchiveFormat.fromName(value) in writable) {
                                        value.dropLast(ArchiveFormat.suffixOf(value).length + 1)
                                    } else value
                                    name = "$base.${option.suffix}"
                                    format = option
                                    menu = false
                                },
                            )
                        }
                    }
                }
                if (name.isNotBlank() && output != name.trim()) ArchiveNote(output)
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(output) },
                enabled = validLeaf(name.trim()) && validLeaf(output) && output.length > ArchiveFormat.suffixOf(output).length + 1,
            ) { Text(stringResource(R.string.browser_compress_confirm)) }
        },
        dismissButton = { CancelArchiveDialog(onDismiss) },
    )
}

@Composable
internal fun ArchiveDialogHost(controller: ArchiveController) {
    val request by controller.prompt.collectAsStateWithLifecycle()
    request?.let { current ->
        key(current) {
            ExtractArchiveDialog(
                request = current,
                check = { controller.plan(current, it) },
                onStart = { mode, plan, password -> controller.start(current, mode, plan, password) },
                onRestore = { controller.restore(current, it) },
                onDismiss = controller::dismiss,
            )
        }
    }
}

@Composable
internal fun ExtractArchiveDialog(
    request: ExtractionRequest,
    check: suspend (String) -> ExtractionPlan,
    onStart: (ExtractionMode, ExtractionPlan?, String) -> Unit,
    onRestore: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val single = request.sources.singleOrNull()
    val resume = BuildConfig.IS_FULL && request.paused != null
    var mode by remember { mutableStateOf(if (resume) ExtractionMode.IN_PLACE else ExtractionMode.KEEP) }
    val inPlace = BuildConfig.IS_FULL && mode == ExtractionMode.IN_PLACE
    val passwordField = remember(inPlace) { TextFieldState() }
    val password = passwordField.text.toString()
    var plan by remember(password) { mutableStateOf<ExtractionPlan?>(null) }
    var error by remember(password) { mutableStateOf<String?>(null) }
    var needsPassword by remember(request, inPlace) { mutableStateOf(!inPlace && request.requiresPassword) }
    var checking by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var askRestore by remember { mutableStateOf(false) }
    val destructive = mode != ExtractionMode.KEEP
    val unknown = stringResource(R.string.common_unknown_error)

    LaunchedEffect(inPlace, attempt) {
        if (!inPlace) return@LaunchedEffect
        checking = true
        error = null
        catchingUnlessCancelled { check(password) }
            .onSuccess { plan = it }
            .onFailure {
                if (it is ArchivePasswordRequired) needsPassword = true
                error = it.message ?: unknown
            }
        checking = false
    }

    if (BuildConfig.IS_FULL && askRestore) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.archive_restore),
            message = stringResource(R.string.archive_restore_note),
            confirmLabel = stringResource(R.string.archive_restore),
            onDismiss = { askRestore = false },
            onConfirm = { onRestore(password) },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Card,
        title = {
            ArchiveTitle(when {
                resume -> stringResource(R.string.archive_resume)
                single != null -> stringResource(R.string.common_extract)
                else -> pluralStringResource(R.plurals.archive_extract_many, request.sources.size, request.sources.size)
            })
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                if (single != null) {
                    Text(
                        single.file.name, maxLines = 2, overflow = TextOverflow.MiddleEllipsis,
                        style = AppText.HEADLINE.style(fontFamily = AppTheme.fontFamily),
                    )
                    val target = plan?.output ?: request.destination ?: single.destination
                    ArchiveNote(stringResource(R.string.archive_destination, target.absolutePath))
                    if (single.volumes.size > 1) {
                        ArchiveNote(pluralStringResource(
                            R.plurals.archive_volumes, single.volumes.size,
                            single.volumes.size, single.file.name, single.volumes.last().file.name,
                        ))
                    }
                } else {
                    ArchiveNote(stringResource(R.string.archive_many_destination))
                }
                if (resume) {
                    ArchiveNote(stringResource(R.string.archive_resume_note))
                } else {
                    Column(Modifier.selectableGroup()) {
                        for (option in ExtractionMode.entries) {
                            val label = when (option) {
                                ExtractionMode.KEEP -> R.string.archive_keep
                                ExtractionMode.DELETE_AFTER -> {
                                    if (!request.allowDeleteAfter) continue
                                    R.string.archive_delete_after
                                }
                                ExtractionMode.IN_PLACE -> {
                                    if (!BuildConfig.IS_FULL || !request.offerInPlace) continue
                                    R.string.archive_in_place
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().defaultMinSize(minHeight = AppSpace.space48)
                                    .selectable(mode == option, role = Role.RadioButton) {
                                        if (mode != option) {
                                            mode = option
                                            plan = null
                                            error = null
                                            checking = false
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                RadioButton(selected = mode == option, onClick = null)
                                Text(stringResource(label), style = AppText.BODY.style(fontFamily = AppTheme.fontFamily))
                            }
                        }
                    }
                }
                if (needsPassword) {
                    OutlinedSecureTextField(
                        state = passwordField,
                        enabled = !checking,
                        label = { Text(stringResource(R.string.archive_password)) },
                        placeholder = { Text(stringResource(R.string.archive_enter_password)) },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        shape = AppShapes.Md,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (inPlace) {
                    if (checking) ArchiveNote(stringResource(R.string.archive_checking))
                    error?.let { ArchiveNote(it, warning = true) }
                    plan?.let { p ->
                        val required = FileFormatters.formatBytes(p.required)
                        val free = FileFormatters.formatBytes(p.free)
                        val space = if (p.paused == null) {
                            stringResource(R.string.archive_space, required, free, FileFormatters.formatBytes(p.normal))
                        } else {
                            stringResource(R.string.archive_resume_space, FileFormatters.formatBytes(p.paused.freed), required, free)
                        }
                        ArchiveNote(space)
                        if (!p.fits) ArchiveNote(stringResource(R.string.archive_no_space), warning = true)
                        if (p.renamed > 0) {
                            ArchiveNote(pluralStringResource(R.plurals.archive_rename_count, p.renamed, p.renamed))
                        }
                    }
                    if (!resume) {
                        val notice = if (plan?.whole == true) R.string.archive_whole else R.string.archive_in_place_note
                        ArchiveNote(stringResource(notice), warning = true)
                    }
                    if (single != null && single.volumes.size > 1) {
                        ArchiveNote(
                            pluralStringResource(R.plurals.archive_volumes_delete, single.volumes.size, single.volumes.size),
                            warning = true,
                        )
                    }
                    if (resume && single?.format?.split == false) {
                        val restoreLabel = stringResource(R.string.archive_restore)
                        TextButton(onClick = { askRestore = true }, enabled = !checking) {
                            Text(restoreLabel)
                        }
                    }
                } else if (destructive) {
                    ArchiveNote(stringResource(R.string.archive_delete_after_note), warning = true)
                }
            }
        },
        confirmButton = {
            val recheck = inPlace && plan?.fits != true
            val label = when {
                recheck -> R.string.archive_check
                resume -> R.string.archive_resume
                destructive -> R.string.archive_confirm_delete
                else -> R.string.common_extract
            }
            Button(
                enabled = !checking && (!needsPassword || password.isNotEmpty()),
                onClick = { if (recheck) attempt++ else onStart(mode, plan, password) },
                colors = if (destructive && !recheck) {
                    ButtonDefaults.buttonColors(
                        containerColor = AppTheme.colorScheme.error,
                        contentColor = AppTheme.colorScheme.onError,
                    )
                } else ButtonDefaults.buttonColors(),
            ) { Text(stringResource(label)) }
        },
        dismissButton = { CancelArchiveDialog(onDismiss) },
    )
}

@Composable
private fun ArchiveTitle(text: String) {
    Text(text, style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily))
}

@Composable
private fun ArchiveNote(text: String, warning: Boolean = false) {
    Text(
        text,
        style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
        color = if (warning) AppTheme.colorScheme.error else AppTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CancelArchiveDialog(onDismiss: () -> Unit) {
    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
}
