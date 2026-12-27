package com.origami.files.ui.screens.preview

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.apk.ApkKeystoreManager
import com.origami.files.data.apk.ApkSigningProfile
import com.origami.files.data.apk.CreateKeystoreRequest
import com.origami.files.data.apk.ImportKeystoreRequest
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.rememberSyncedTextFieldState
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class KeystoreFormMode { NONE, CREATE, IMPORT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApkKeystoreSheet(
    keystoreManager: ApkKeystoreManager,
    profiles: List<ApkSigningProfile>,
    selectedProfileId: String,
    onSelectProfile: (String) -> Unit,
    onProfilesChanged: (List<ApkSigningProfile>, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = AppTheme.colorScheme
    var formMode by remember { mutableStateOf(KeystoreFormMode.NONE) }
    var busy by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<ApkSigningProfile?>(null) }
    var createName by remember { mutableStateOf("") }
    var createAlias by remember { mutableStateOf("release") }
    var createCn by remember { mutableStateOf("") }
    var createOrg by remember { mutableStateOf("") }
    var createPass by remember { mutableStateOf("") }
    var importName by remember { mutableStateOf("") }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    var importDisplayName by remember { mutableStateOf("") }
    var importStorePass by remember { mutableStateOf("") }
    var importAlias by remember { mutableStateOf("") }
    var importKeyPass by remember { mutableStateOf("") }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importUri = uri
            importDisplayName = queryDisplayName(context, uri) ?: "keystore"
            if (importName.isBlank()) {
                importName = importDisplayName.substringBeforeLast('.')
            }
            formError = null
        }
    }

    suspend fun refresh(selectId: String?) = runCatching { keystoreManager.listProfiles() }
        .onSuccess { onProfilesChanged(it, selectId) }
        .onFailure { formError = it.message }
        .isSuccess

    fun submit(fallback: String, action: suspend () -> ApkSigningProfile, onDone: () -> Unit) {
        scope.launch {
            busy = true
            formError = null
            runCatching { action() }
                .onFailure {
                    if (it is CancellationException) throw it
                    formError = it.message ?: fallback
                }
                .onSuccess {
                    if (refresh(it.id)) {
                        onDone()
                        formMode = KeystoreFormMode.NONE
                    }
                }
            busy = false
        }
    }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space8),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            Text(
                text = stringResource(R.string.apk_ks_title),
                style = apkStyle(AppText.TITLE3, emphasized = true),
                color = scheme.onSurface,
            )
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                profiles.forEach { profile ->
                    val selected = profile.id == selectedProfileId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.Lg)
                            .background(
                                if (selected) {
                                    scheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    currentSurfaceColor(SurfaceLevel.CARD)
                                },
                            )
                            .border(
                                width = AppSizes.hairline,
                                color = if (selected) {
                                    scheme.primary.copy(alpha = 0.7f)
                                } else {
                                    scheme.outlineVariant.copy(alpha = 0.5f)
                                },
                                shape = AppShapes.Lg,
                            )
                            .clickable { onSelectProfile(profile.id) }
                            .padding(AppSpace.space12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        Icon(
                            imageVector = if (selected) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.RadioButtonUnchecked
                            },
                            contentDescription = null,
                            tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                            ) {
                                Text(
                                    text = profile.name,
                                    style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (profile.isBuiltIn) {
                                    ApkTintedBadge(
                                        text = stringResource(R.string.apk_ks_builtin_badge),
                                        tint = scheme.primary,
                                    )
                                }
                            }
                            Text(
                                text = "${profile.storeType} · ${profile.alias}",
                                style = apkStyle(AppText.CAPTION2),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            if (profile.sha256.isNotBlank()) {
                                Text(
                                    text = "${profile.sha256.take(35)}…",
                                    style = apkStyle(AppText.CAPTION2, mono = true),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (!profile.isBuiltIn) {
                            IconButton(onClick = { pendingDelete = profile }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.common_delete),
                                    tint = AppTheme.status.destructive,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                ApkPillAction(
                    label = stringResource(R.string.apk_ks_create_btn),
                    icon = Icons.Rounded.Add,
                    onClick = {
                        formError = null
                        formMode = if (formMode == KeystoreFormMode.CREATE) {
                            KeystoreFormMode.NONE
                        } else {
                            KeystoreFormMode.CREATE
                        }
                    },
                    modifier = Modifier.weight(1f),
                    tonal = true,
                )
                ApkPillAction(
                    label = stringResource(R.string.apk_ks_import_btn),
                    icon = Icons.Rounded.FileUpload,
                    onClick = {
                        formError = null
                        formMode = if (formMode == KeystoreFormMode.IMPORT) {
                            KeystoreFormMode.NONE
                        } else {
                            KeystoreFormMode.IMPORT
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            AnimatedVisibility(visible = formMode == KeystoreFormMode.CREATE) {
                KeystoreFormCard(
                    error = formError,
                    busy = busy,
                    enabled = createName.isNotBlank() && createAlias.isNotBlank() && createPass.length >= 6,
                    submitRes = R.string.apk_ks_create_btn,
                    submitIcon = Icons.Rounded.Key,
                    onSubmit = {
                        submit(
                            fallback = "Failed to generate keystore",
                            action = {
                                keystoreManager.createKeystore(
                                    CreateKeystoreRequest(
                                        profileName = createName.trim(),
                                        alias = createAlias.trim(),
                                        storePassword = createPass,
                                        keyPassword = createPass,
                                        commonName = createCn.trim().ifBlank { createName.trim() },
                                        organization = createOrg.trim(),
                                    ),
                                ).getOrThrow()
                            },
                        ) {
                            createName = ""
                            createPass = ""
                            createCn = ""
                            createOrg = ""
                        }
                    },
                ) {
                    KeystoreField(
                        value = createName,
                        onValueChange = { createName = it },
                        labelRes = R.string.apk_ks_name_hint,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        KeystoreField(
                            value = createAlias,
                            onValueChange = { createAlias = it },
                            labelRes = R.string.apk_ks_alias_hint,
                            modifier = Modifier.weight(1f),
                        )
                        KeystoreField(
                            value = createCn,
                            onValueChange = { createCn = it },
                            labelRes = R.string.apk_ks_cn_hint,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    KeystoreField(
                        value = createOrg,
                        onValueChange = { createOrg = it },
                        labelRes = R.string.apk_ks_org_hint,
                    )
                    KeystoreField(
                        value = createPass,
                        onValueChange = { createPass = it },
                        labelRes = R.string.apk_ks_pass_hint,
                        password = true,
                    )
                }
            }
            AnimatedVisibility(visible = formMode == KeystoreFormMode.IMPORT) {
                KeystoreFormCard(
                    error = formError,
                    busy = busy,
                    enabled = importUri != null && importStorePass.isNotEmpty(),
                    submitRes = R.string.apk_ks_import_btn,
                    onSubmit = {
                        val uri = importUri ?: return@KeystoreFormCard
                        submit(
                            fallback = "Failed to import keystore",
                            action = {
                                withContext(Dispatchers.IO) {
                                    val ext = importDisplayName
                                        .substringAfterLast('.', "")
                                        .filter(Char::isLetterOrDigit)
                                        .take(12)
                                        .ifBlank { "keystore" }
                                    val tmp = File.createTempFile("imp_ks_", ".$ext", context.cacheDir)
                                    try {
                                        val input = context.contentResolver.openInputStream(uri)
                                            ?: error("Unable to read selected file")
                                        input.use { s ->
                                            tmp.outputStream().use { ApkKeystoreManager.copyBounded(s, it) }
                                        }
                                        keystoreManager.importKeystore(
                                            ImportKeystoreRequest(
                                                profileName = importName.trim()
                                                    .ifBlank { importDisplayName.substringBeforeLast('.') },
                                                sourceFile = tmp,
                                                storePassword = importStorePass,
                                                alias = importAlias.trim(),
                                                keyPassword = importKeyPass.ifBlank { importStorePass },
                                            ),
                                        ).getOrThrow()
                                    } finally {
                                        tmp.delete()
                                    }
                                }
                            },
                        ) {
                            importUri = null
                            importDisplayName = ""
                            importName = ""
                            importStorePass = ""
                            importAlias = ""
                            importKeyPass = ""
                        }
                    },
                ) {
                    ApkPillAction(
                        label = if (importDisplayName.isNotBlank()) {
                            stringResource(R.string.apk_ks_picked_file, importDisplayName)
                        } else {
                            stringResource(R.string.apk_ks_pick_file)
                        },
                        icon = Icons.Rounded.FileUpload,
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KeystoreField(
                        value = importName,
                        onValueChange = { importName = it },
                        labelRes = R.string.apk_ks_name_hint,
                    )
                    KeystoreField(
                        value = importStorePass,
                        onValueChange = { importStorePass = it },
                        labelRes = R.string.apk_ks_pass_hint,
                        password = true,
                    )
                    KeystoreField(
                        value = importAlias,
                        onValueChange = { importAlias = it },
                        labelRes = R.string.apk_ks_alias_optional,
                    )
                    KeystoreField(
                        value = importKeyPass,
                        onValueChange = { importKeyPass = it },
                        labelRes = R.string.apk_ks_keypass_hint,
                        password = true,
                    )
                }
            }
            Spacer(Modifier.height(AppSpace.space8))
        }
    }
    pendingDelete?.let { profile ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.common_delete),
            message = profile.name,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    runCatching { keystoreManager.deleteProfile(profile.id) }
                        .onFailure {
                            formError = it.message
                            return@launch
                        }
                    refresh(
                        if (selectedProfileId == profile.id) {
                            ApkKeystoreManager.BUILTIN_DEBUG_ID
                        } else {
                            null
                        },
                    )
                }
            },
        )
    }
}

@Composable
private fun KeystoreFormCard(
    error: String?,
    busy: Boolean,
    enabled: Boolean,
    submitRes: Int,
    submitIcon: ImageVector? = null,
    onSubmit: () -> Unit,
    fields: @Composable ColumnScope.() -> Unit,
) = ApkCard(AppSpace.space14) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
        fields()
        error?.let {
            Text(it, style = apkStyle(AppText.CAPTION1), color = AppTheme.status.destructive)
        }
        Button(
            enabled = !busy && enabled,
            onClick = onSubmit,
            shape = AppShapes.Full,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (busy) {
                LoadingIndicator(Modifier.size(18.dp))
            } else {
                if (submitIcon != null) {
                    Icon(submitIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(AppSpace.space6))
                }
                Text(stringResource(submitRes))
            }
        }
    }
}

@Composable
private fun KeystoreField(
    value: String,
    onValueChange: (String) -> Unit,
    labelRes: Int,
    modifier: Modifier = Modifier.fillMaxWidth(),
    password: Boolean = false,
) {
    if (password) {
        val state = rememberSyncedTextFieldState(value = value, onValueChange = onValueChange)
        OutlinedSecureTextField(
            state = state,
            label = { Text(stringResource(labelRes)) },
            textObfuscationMode = TextObfuscationMode.Hidden,
            modifier = modifier,
        )
    } else {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(stringResource(labelRes)) },
            singleLine = true,
            modifier = modifier,
        )
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
}.getOrNull()
