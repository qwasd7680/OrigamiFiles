package com.origami.files.ui.screens.preview

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.apk.*
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class KeystoreFormMode { NONE, CREATE, IMPORT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApkKeystoreSheet(
    keystoreManager: ApkKeystoreManager, profiles: List<ApkSigningProfile>, selectedProfileId: String,
    onSelectProfile: (String) -> Unit, onProfilesChanged: (List<ApkSigningProfile>, String?) -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = AppTheme.colorScheme
    var formMode by remember { mutableStateOf(KeystoreFormMode.NONE) }
    var busy by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<ApkSigningProfile?>(null) }
    var createName by remember { mutableStateOf("") }; var createAlias by remember { mutableStateOf("release") }
    var createCn by remember { mutableStateOf("") }; var createOrg by remember { mutableStateOf("") }; var createPass by remember { mutableStateOf("") }
    var importName by remember { mutableStateOf("") }; var importUri by remember { mutableStateOf<Uri?>(null) }
    var importDisplayName by remember { mutableStateOf("") }; var importStorePass by remember { mutableStateOf("") }
    var importAlias by remember { mutableStateOf("") }; var importKeyPass by remember { mutableStateOf("") }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importUri = uri; importDisplayName = queryDisplayName(context, uri) ?: "keystore"
            if (importName.isBlank()) importName = importDisplayName.substringBeforeLast('.'); formError = null
        }
    }
    suspend fun refresh(selectId: String?) = runCatching { keystoreManager.listProfiles() }
        .onSuccess { onProfilesChanged(it, selectId) }.onFailure { formError = it.message }.isSuccess
    fun submit(fallback: String, action: suspend () -> ApkSigningProfile, onDone: () -> Unit) {
        scope.launch {
            busy = true; formError = null
            runCatching { action() }
                .onFailure { if (it is CancellationException) throw it; formError = it.message ?: fallback }
                .onSuccess { if (refresh(it.id)) { onDone(); formMode = KeystoreFormMode.NONE } }
            busy = false
        }
    }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = AppSpace.space16, vertical = AppSpace.space8), verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
            Text(stringResource(R.string.apk_ks_title), style = apkStyle(AppText.TITLE3, true), color = scheme.onSurface)
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                profiles.forEach { profile ->
                    val selected = profile.id == selectedProfileId
                    Row(
                        Modifier.fillMaxWidth().clip(AppShapes.Lg)
                            .background(if (selected) scheme.primaryContainer.copy(alpha = 0.45f) else currentSurfaceColor(SurfaceLevel.CARD))
                            .border(AppSizes.hairline, if (selected) scheme.primary.copy(alpha = 0.7f) else scheme.outlineVariant.copy(alpha = 0.5f), AppShapes.Lg)
                            .clickable { onSelectProfile(profile.id) }.padding(AppSpace.space12),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (selected) scheme.primary else scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                                Text(profile.name, style = apkStyle(AppText.SUBHEADLINE, true), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (profile.isBuiltIn) ApkTintedBadge(stringResource(R.string.apk_ks_builtin_badge), scheme.primary)
                            }
                            Text("${profile.storeType} · ${profile.alias}", style = apkStyle(AppText.CAPTION2), color = scheme.onSurfaceVariant, maxLines = 1)
                            if (profile.sha256.isNotBlank()) Text("${profile.sha256.take(35)}…", style = apkStyle(AppText.CAPTION2, mono = true), color = scheme.onSurfaceVariant, maxLines = 1)
                        }
                        if (!profile.isBuiltIn) IconButton({ pendingDelete = profile }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.common_delete), tint = AppTheme.status.destructive, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                ApkPillAction(stringResource(R.string.apk_ks_create_btn), Icons.Rounded.Add, { formError = null; formMode = if (formMode == KeystoreFormMode.CREATE) KeystoreFormMode.NONE else KeystoreFormMode.CREATE }, Modifier.weight(1f), tonal = true)
                ApkPillAction(stringResource(R.string.apk_ks_import_btn), Icons.Rounded.FileUpload, { formError = null; formMode = if (formMode == KeystoreFormMode.IMPORT) KeystoreFormMode.NONE else KeystoreFormMode.IMPORT }, Modifier.weight(1f))
            }
            AnimatedVisibility(formMode == KeystoreFormMode.CREATE) {
                KeystoreFormCard(formError, busy, createName.isNotBlank() && createAlias.isNotBlank() && createPass.length >= 6, R.string.apk_ks_create_btn, Icons.Rounded.Key, {
                    submit("Failed to generate keystore", {
                        keystoreManager.createKeystore(CreateKeystoreRequest(createName.trim(), createAlias.trim(), createPass, createCn.trim().ifBlank { createName.trim() }, createOrg.trim())).getOrThrow()
                    }) { createName = ""; createPass = ""; createCn = ""; createOrg = "" }
                }) {
                    KeystoreField(createName, { createName = it }, R.string.apk_ks_name_hint)
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        KeystoreField(createAlias, { createAlias = it }, R.string.apk_ks_alias_hint, Modifier.weight(1f))
                        KeystoreField(createCn, { createCn = it }, R.string.apk_ks_cn_hint, Modifier.weight(1f))
                    }
                    KeystoreField(createOrg, { createOrg = it }, R.string.apk_ks_org_hint)
                    KeystoreField(createPass, { createPass = it }, R.string.apk_ks_pass_hint, password = true)
                }
            }
            AnimatedVisibility(formMode == KeystoreFormMode.IMPORT) {
                KeystoreFormCard(formError, busy, importUri != null && importStorePass.isNotEmpty(), R.string.apk_ks_import_btn, onSubmit = {
                    val uri = importUri ?: return@KeystoreFormCard
                    submit("Failed to import keystore", {
                        withContext(Dispatchers.IO) {
                            val ext = importDisplayName.substringAfterLast('.', "").filter(Char::isLetterOrDigit).take(12).ifBlank { "keystore" }
                            val tmp = File.createTempFile("imp_ks_", ".$ext", context.cacheDir)
                            try {
                                (context.contentResolver.openInputStream(uri) ?: error("Unable to read selected file")).use { s -> tmp.outputStream().use { ApkKeystoreManager.copyBounded(s, it) } }
                                keystoreManager.importKeystore(ImportKeystoreRequest(importName.trim().ifBlank { importDisplayName.substringBeforeLast('.') }, tmp, importStorePass, importAlias.trim(), importKeyPass.ifBlank { importStorePass })).getOrThrow()
                            } finally { tmp.delete() }
                        }
                    }) { importUri = null; importDisplayName = ""; importName = ""; importStorePass = ""; importAlias = ""; importKeyPass = "" }
                }) {
                    ApkPillAction(if (importDisplayName.isNotBlank()) stringResource(R.string.apk_ks_picked_file, importDisplayName) else stringResource(R.string.apk_ks_pick_file), Icons.Rounded.FileUpload, { filePicker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth())
                    KeystoreField(importName, { importName = it }, R.string.apk_ks_name_hint)
                    KeystoreField(importStorePass, { importStorePass = it }, R.string.apk_ks_pass_hint, password = true)
                    KeystoreField(importAlias, { importAlias = it }, R.string.apk_ks_alias_optional)
                    KeystoreField(importKeyPass, { importKeyPass = it }, R.string.apk_ks_keypass_hint, password = true)
                }
            }
            Spacer(Modifier.height(AppSpace.space8))
        }
    }
    pendingDelete?.let { profile ->
        ConfirmDeleteDialog(stringResource(R.string.common_delete), profile.name, onDismiss = { pendingDelete = null }, onConfirm = {
            pendingDelete = null
            scope.launch {
                runCatching { keystoreManager.deleteProfile(profile.id) }.onFailure { formError = it.message; return@launch }
                refresh(if (selectedProfileId == profile.id) ApkKeystoreManager.BUILTIN_DEBUG_ID else null)
            }
        })
    }
}

@Composable
private fun KeystoreFormCard(error: String?, busy: Boolean, enabled: Boolean, submitRes: Int, submitIcon: ImageVector? = null, onSubmit: () -> Unit, fields: @Composable ColumnScope.() -> Unit) =
    ApkCard(AppSpace.space14) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
            fields()
            error?.let { Text(it, style = apkStyle(AppText.CAPTION1), color = AppTheme.status.destructive) }
            Button(enabled = !busy && enabled, onClick = onSubmit, shape = AppShapes.Full, modifier = Modifier.fillMaxWidth()) {
                if (busy) LoadingIndicator(Modifier.size(18.dp)) else {
                    if (submitIcon != null) { Icon(submitIcon, null, Modifier.size(16.dp)); Spacer(Modifier.width(AppSpace.space6)) }
                    Text(stringResource(submitRes))
                }
            }
        }
    }

@Composable
private fun KeystoreField(value: String, onValueChange: (String) -> Unit, labelRes: Int, modifier: Modifier = Modifier.fillMaxWidth(), password: Boolean = false) =
    OutlinedTextField(value, onValueChange, label = { Text(stringResource(labelRes)) }, singleLine = true, visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None, modifier = modifier)

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull()
