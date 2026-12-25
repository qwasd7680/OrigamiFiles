package com.origami.files.ui.screens.preview

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.apk.ApkKeystoreManager
import com.origami.files.data.apk.ApkSigningProfile
import com.origami.files.data.apk.CreateKeystoreRequest
import com.origami.files.data.apk.ImportKeystoreRequest
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class KeystoreFormMode {
    NONE,
    CREATE,
    IMPORT,
}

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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var formMode by remember { mutableStateOf(KeystoreFormMode.NONE) }
    var busy by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }

    // Create fields
    var createName by remember { mutableStateOf("") }
    var createAlias by remember { mutableStateOf("release") }
    var createCn by remember { mutableStateOf("") }
    var createOrg by remember { mutableStateOf("") }
    var createPass by remember { mutableStateOf("") }

    // Import fields
    var importName by remember { mutableStateOf("") }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    var importDisplayName by remember { mutableStateOf("") }
    var importStorePass by remember { mutableStateOf("") }
    var importAlias by remember { mutableStateOf("") }
    var importKeyPass by remember { mutableStateOf("") }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importUri = uri
            val name = queryDisplayName(context, uri) ?: "keystore"
            importDisplayName = name
            if (importName.isBlank()) {
                importName = name.substringBeforeLast('.')
            }
            formError = null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        ElevatedSurfaceTheme {
            val scheme = AppTheme.colorScheme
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
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )

                // Saved Signing Profiles
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    profiles.forEach { profile ->
                        val selected = profile.id == selectedProfileId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Lg)
                                .background(
                                    if (selected) scheme.primaryContainer.copy(alpha = 0.45f)
                                    else currentSurfaceColor(SurfaceLevel.CARD),
                                )
                                .border(
                                    AppSizes.hairline,
                                    if (selected) scheme.primary.copy(alpha = 0.7f) else scheme.outlineVariant.copy(alpha = 0.5f),
                                    AppShapes.Lg,
                                )
                                .clickable { onSelectProfile(profile.id) }
                                .padding(AppSpace.space12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                        ) {
                            Icon(
                                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                ) {
                                    Text(
                                        text = profile.name,
                                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (profile.isBuiltIn) {
                                        Box(
                                            modifier = Modifier
                                                .clip(AppShapes.Full)
                                                .background(scheme.primary.copy(alpha = 0.14f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.apk_ks_builtin_badge),
                                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                color = scheme.primary,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${profile.storeType} · ${profile.alias}",
                                    style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                if (profile.sha256.isNotBlank()) {
                                    Text(
                                        text = profile.sha256.take(35) + "…",
                                        style = AppText.CAPTION2.style(fontFamily = FontFamily.Monospace),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (!profile.isBuiltIn) {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching { keystoreManager.deleteProfile(profile.id) }.getOrElse { formError = it.message; return@launch }
                                            val refreshed = runCatching { keystoreManager.listProfiles() }.getOrElse { formError = it.message; busy = false; return@launch }
                                            val fallbackId = if (selectedProfileId == profile.id) {
                                                ApkKeystoreManager.BUILTIN_DEBUG_ID
                                            } else null
                                            onProfilesChanged(refreshed, fallbackId)
                                        }
                                    },
                                ) {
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

                // Action buttons to toggle Create / Import forms
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    FilledTonalButton(
                        onClick = {
                            formError = null
                            formMode = if (formMode == KeystoreFormMode.CREATE) KeystoreFormMode.NONE else KeystoreFormMode.CREATE
                        },
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(AppSpace.space4))
                        Text(stringResource(R.string.apk_ks_create_btn), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            formError = null
                            formMode = if (formMode == KeystoreFormMode.IMPORT) KeystoreFormMode.NONE else KeystoreFormMode.IMPORT
                        },
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(AppSpace.space4))
                        Text(stringResource(R.string.apk_ks_import_btn), maxLines = 1)
                    }
                }

                // Inline Generate Self-Signed Keystore Form
                AnimatedVisibility(visible = formMode == KeystoreFormMode.CREATE) {
                    DashboardCard(padding = PaddingValues(AppSpace.space14)) {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            OutlinedTextField(
                                value = createName,
                                onValueChange = { createName = it },
                                label = { Text(stringResource(R.string.apk_ks_name_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                OutlinedTextField(
                                    value = createAlias,
                                    onValueChange = { createAlias = it },
                                    label = { Text(stringResource(R.string.apk_ks_alias_hint)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = createCn,
                                    onValueChange = { createCn = it },
                                    label = { Text(stringResource(R.string.apk_ks_cn_hint)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            OutlinedTextField(
                                value = createOrg,
                                onValueChange = { createOrg = it },
                                label = { Text(stringResource(R.string.apk_ks_org_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = createPass,
                                onValueChange = { createPass = it },
                                label = { Text(stringResource(R.string.apk_ks_pass_hint)) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            formError?.let { err ->
                                Text(
                                    text = err,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = AppTheme.status.destructive,
                                )
                            }
                            Button(
                                enabled = !busy && createName.isNotBlank() && createAlias.isNotBlank() && createPass.length >= 6,
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        formError = null
                                        keystoreManager.createKeystore(
                                            CreateKeystoreRequest(
                                                profileName = createName.trim(),
                                                alias = createAlias.trim(),
                                                storePassword = createPass,
                                                commonName = createCn.trim().ifBlank { createName.trim() },
                                                organization = createOrg.trim(),
                                            ),
                                        ).onSuccess { created ->
                                            val refreshed = runCatching { keystoreManager.listProfiles() }.getOrElse { formError = it.message; busy = false; return@launch }
                                            onProfilesChanged(refreshed, created.id)
                                            createName = ""
                                            createPass = ""
                                            createCn = ""
                                            createOrg = ""
                                            formMode = KeystoreFormMode.NONE
                                        }.onFailure { err ->
                                            formError = err.message ?: "Failed to generate keystore"
                                        }
                                        busy = false
                                    }
                                },
                                shape = AppShapes.Full,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (busy) {
                                    LoadingIndicator(modifier = Modifier.size(18.dp))
                                } else {
                                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(AppSpace.space6))
                                    Text(stringResource(R.string.apk_ks_create_btn))
                                }
                            }
                        }
                    }
                }

                // Inline Import Existing JKS / PKCS12 / BKS Keystore Form
                AnimatedVisibility(visible = formMode == KeystoreFormMode.IMPORT) {
                    DashboardCard(padding = PaddingValues(AppSpace.space14)) {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            OutlinedButton(
                                onClick = { filePicker.launch(arrayOf("*/*")) },
                                shape = AppShapes.Full,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(AppSpace.space6))
                                Text(
                                    text = if (importDisplayName.isNotBlank()) {
                                        stringResource(R.string.apk_ks_picked_file, importDisplayName)
                                    } else {
                                        stringResource(R.string.apk_ks_pick_file)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OutlinedTextField(
                                value = importName,
                                onValueChange = { importName = it },
                                label = { Text(stringResource(R.string.apk_ks_name_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = importStorePass,
                                onValueChange = { importStorePass = it },
                                label = { Text(stringResource(R.string.apk_ks_pass_hint)) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = importAlias,
                                onValueChange = { importAlias = it },
                                label = { Text(stringResource(R.string.apk_ks_alias_optional)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = importKeyPass,
                                onValueChange = { importKeyPass = it },
                                label = { Text(stringResource(R.string.apk_ks_keypass_hint)) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            formError?.let { err ->
                                Text(
                                    text = err,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = AppTheme.status.destructive,
                                )
                            }
                            Button(
                                enabled = !busy && importUri != null && importStorePass.isNotEmpty(),
                                onClick = {
                                    val pickedUri = importUri ?: return@Button
                                    scope.launch {
                                        busy = true
                                        formError = null
                                        val result = runCatching {
                                            withContext(Dispatchers.IO) {
                                                val ext = importDisplayName.substringAfterLast('.', "")
                                                    .filter { it.isLetterOrDigit() }.take(12).ifBlank { "keystore" }
                                                val tmp = File.createTempFile("imp_ks_", ".$ext", context.cacheDir)
                                                try {
                                                    val input = context.contentResolver.openInputStream(pickedUri)
                                                        ?: error("Unable to read selected file")
                                                    input.use { stream ->
                                                        tmp.outputStream().use { out ->
                                                            ApkKeystoreManager.copyBounded(stream, out)
                                                        }
                                                    }
                                                    keystoreManager.importKeystore(
                                                        ImportKeystoreRequest(
                                                            profileName = importName.trim().ifBlank { importDisplayName.substringBeforeLast('.') },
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
                                        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                                        result.onSuccess { imported ->
                                            val refreshed = runCatching { keystoreManager.listProfiles() }.getOrElse { formError = it.message; busy = false; return@launch }
                                            onProfilesChanged(refreshed, imported.id)
                                            importUri = null
                                            importDisplayName = ""
                                            importName = ""
                                            importStorePass = ""
                                            importAlias = ""
                                            importKeyPass = ""
                                            formMode = KeystoreFormMode.NONE
                                        }.onFailure { err ->
                                            formError = err.message ?: "Failed to import keystore"
                                        }
                                        busy = false
                                    }
                                },
                                shape = AppShapes.Full,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (busy) {
                                    LoadingIndicator(modifier = Modifier.size(18.dp))
                                } else {
                                    Text(stringResource(R.string.apk_ks_import_btn))
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(AppSpace.space8))
            }
        }
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
