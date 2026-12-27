package com.origami.files.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.origami.files.R
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import kotlinx.coroutines.launch
import java.util.UUID

/** Modal editor for remote server connections (SMB / FTP / SFTP / WebDAV). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmbConnectionSheet(
    initial: SmbConnectionConfig?,
    onTest: suspend (SmbConnectionConfig) -> Result<Int>,
    onSave: (SmbConnectionConfig, Boolean) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var protocol by remember(initial?.id) { mutableStateOf(initial?.protocol ?: RemoteProtocol.SMB) }
    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var host by remember(initial?.id) { mutableStateOf(initial?.host ?: "") }
    var port by remember(initial?.id) { mutableStateOf((initial?.port ?: protocol.defaultPort).toString()) }
    var shareName by remember(initial?.id) { mutableStateOf(initial?.shareName ?: "") }
    var domain by remember(initial?.id) { mutableStateOf(initial?.domain ?: "") }
    var anonymous by remember(initial?.id) { mutableStateOf(initial?.anonymous ?: false) }
    var passiveMode by remember(initial?.id) { mutableStateOf(initial?.passiveMode ?: true) }
    var useHttps by remember(initial?.id) { mutableStateOf(initial?.useHttps ?: false) }
    var username by remember(initial?.id) { mutableStateOf(initial?.username ?: "") }
    var password by remember(initial?.id) { mutableStateOf(initial?.password ?: "") }
    var passwordVisible by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Result<Int>?>(null) }
    var showErrors by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun defPort(p: RemoteProtocol, https: Boolean) = if (p == RemoteProtocol.WEBDAV && https) 443 else p.defaultPort
    fun switchProto(next: RemoteProtocol) {
        if (next == protocol) return
        val cur = port.toIntOrNull()
        protocol = next
        if (cur == null || cur == 443 || RemoteProtocol.entries.any { it.defaultPort == cur }) port = defPort(next, useHttps).toString()
        if (next == RemoteProtocol.SFTP) anonymous = false
        testStatus = null
    }
    fun buildConfig() = SmbConnectionConfig(
        initial?.id ?: UUID.randomUUID().toString(), name.trim(), host.trim().removeSurrounding("[", "]"),
        port.toIntOrNull()?.takeIf { it in 1..65535 } ?: defPort(protocol, useHttps), shareName.trim().trim('/', '\\'),
        if (protocol == RemoteProtocol.SMB) domain.trim() else "",
        if (anonymous && protocol != RemoteProtocol.SFTP) "" else username.trim(),
        if (anonymous && protocol != RemoteProtocol.SFTP) "" else password,
        anonymous && protocol != RemoteProtocol.SFTP, protocol, passiveMode, protocol == RemoteProtocol.WEBDAV && useHttps,
    )
    fun validate(): Boolean {
        val srvErr = host.isBlank() || (protocol == RemoteProtocol.SMB && shareName.isBlank())
        if (!srvErr && !(protocol == RemoteProtocol.SFTP && username.isBlank())) return true
        showErrors = true; scope.launch { listState.animateScrollToItem(if (srvErr) 1 else 2) }; return false
    }

    if (confirmDelete && initial != null && onDelete != null) {
        ConfirmDeleteDialog(
            stringResource(R.string.remote_btn_delete), name.ifBlank { host },
            onConfirm = { confirmDelete = false; onDelete(initial.id); onDismiss() }, onDismiss = { confirmDelete = false },
        )
    }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        val margin = AppTheme.spacing.listInsets.margin
        val lead = AppTheme.spacing.listInsets.leading
        val labelStyle = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily)
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current

        Row(Modifier.fillMaxWidth().padding(horizontal = margin, vertical = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            Text(stringResource(if (initial == null) R.string.remote_title_add else R.string.remote_title_edit), style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            AnimatedVisibility(testStatus != null, enter = fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)), exit = fadeOut(tween(AppDurations.OVERLAY_EXIT_MS))) {
                testStatus?.let { r ->
                    StatusPill(if (r.isSuccess) stringResource(R.string.remote_test_ok, r.getOrThrow()) else r.exceptionOrNull()?.message?.take(20) ?: stringResource(R.string.remote_test_fail), isWarning = r.isFailure)
                }
            }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().imePadding(), contentPadding = PaddingValues(top = AppSpace.space6, bottom = AppSpace.space28)) {
            item(key = "protocol_picker") {
                Column(Modifier.fillMaxWidth().padding(horizontal = margin), verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        RemoteProtocol.entries.forEach { p -> PillChip(p.label, p == protocol, { switchProto(p) }) }
                    }
                    Text(stringResource(when (protocol) { RemoteProtocol.SMB -> R.string.remote_desc_smb; RemoteProtocol.FTP -> R.string.remote_desc_ftp; RemoteProtocol.SFTP -> R.string.remote_desc_sftp; RemoteProtocol.WEBDAV -> R.string.remote_desc_webdav }), style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                }
            }
            item(key = "server_info") {
                val labels = listOf(stringResource(R.string.remote_label_alias), stringResource(R.string.remote_label_host), stringResource(R.string.remote_label_port), stringResource(when (protocol) { RemoteProtocol.SMB -> R.string.remote_label_share; RemoteProtocol.WEBDAV -> R.string.remote_label_webdav_path; else -> R.string.remote_label_init_path }))
                val maxW = remember(labels, labelStyle, density) { with(density) { labels.maxOf { measurer.measure(it, labelStyle).size.width }.toDp() } }
                ListSectionHeader(stringResource(R.string.remote_section_server), topPadding = AppSpace.space16)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stack = maxW > (maxWidth - margin * 2 - lead * 2).coerceAtLeast(AppSpace.space72) * 0.40f
                    val lw = maxW + AppSpace.space12
                    val hostPh = stringResource(when (protocol) { RemoteProtocol.SMB -> R.string.remote_ph_host_smb; RemoteProtocol.FTP -> R.string.remote_ph_host_ftp; RemoteProtocol.SFTP -> R.string.remote_ph_host_sftp; RemoteProtocol.WEBDAV -> R.string.remote_ph_host_webdav })
                    val sharePh = stringResource(when (protocol) { RemoteProtocol.SMB -> R.string.remote_ph_share_smb; RemoteProtocol.FTP -> R.string.remote_ph_path_ftp; RemoteProtocol.SFTP -> R.string.remote_ph_path_sftp; RemoteProtocol.WEBDAV -> R.string.remote_ph_path_webdav })
                    GroupedListSection {
                        FormInputRow(labels[0], name, { name = it }, stringResource(R.string.remote_ph_alias), lw, stack)
                        ListRowDivider()
                        FormInputRow(labels[1], host, { input ->
                            val parsed = SmbPathUtils.parseEndpoint(input)
                            if (parsed != null) {
                                val np = parsed.protocol ?: protocol; val nh = parsed.useHttps ?: useHttps
                                parsed.protocol?.let(::switchProto); parsed.useHttps?.let { useHttps = it }
                                host = parsed.host; port = (parsed.port ?: defPort(np, nh)).toString(); parsed.shareName?.let { shareName = it }
                            } else host = input
                        }, hostPh, lw, stack, if (showErrors && host.isBlank()) stringResource(R.string.remote_err_host_required) else null)
                        ListRowDivider()
                        FormInputRow(labels[2], port, { port = it.filter(Char::isDigit).take(5) }, defPort(protocol, useHttps).toString(), lw, stack, keyboardType = KeyboardType.Number)
                        ListRowDivider()
                        FormInputRow(labels[3], shareName, { shareName = it }, sharePh, lw, stack, if (showErrors && protocol == RemoteProtocol.SMB && shareName.isBlank()) stringResource(R.string.remote_err_share_required) else null)
                    }
                }
            }
            item(key = "auth_info") {
                val domLbl = stringResource(R.string.remote_label_domain); val usrLbl = stringResource(R.string.remote_label_user); val pwdLbl = stringResource(R.string.remote_label_pass)
                val maxW = remember(domLbl, usrLbl, pwdLbl, protocol, labelStyle, density) { with(density) { (if (protocol == RemoteProtocol.SMB) listOf(domLbl, usrLbl, pwdLbl) else listOf(usrLbl, pwdLbl)).maxOf { measurer.measure(it, labelStyle).size.width }.toDp() } }
                ListSectionHeader(stringResource(R.string.remote_section_auth), topPadding = AppSpace.space18)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stack = maxW > (maxWidth - margin * 2 - lead * 2).coerceAtLeast(AppSpace.space72) * 0.40f
                    val lw = maxW + AppSpace.space12
                    GroupedListSection {
                        var div = false; @Composable fun sep() { if (div) ListRowDivider(); div = true }
                        if (protocol == RemoteProtocol.WEBDAV) {
                            sep(); PrismSwitchRow(stringResource(R.string.remote_https_title), useHttps, { on -> val c = port.toIntOrNull(); if (c == null || c == 80 || c == 443) port = if (on) "443" else "80"; useHttps = on; testStatus = null }, subtitle = stringResource(R.string.remote_https_sub))
                        }
                        if (protocol != RemoteProtocol.SFTP) { sep(); PrismSwitchRow(stringResource(R.string.remote_anon_title), anonymous, { anonymous = it }, subtitle = stringResource(R.string.remote_anon_sub)) }
                        if (protocol == RemoteProtocol.FTP) { sep(); PrismSwitchRow(stringResource(R.string.remote_pasv_title), passiveMode, { passiveMode = it }, subtitle = stringResource(R.string.remote_pasv_sub)) }
                        if (!anonymous || protocol == RemoteProtocol.SFTP) {
                            if (protocol == RemoteProtocol.SMB) { sep(); FormInputRow(domLbl, domain, { domain = it }, stringResource(R.string.remote_ph_domain), lw, stack) }
                            sep(); FormInputRow(usrLbl, username, { username = it }, stringResource(if (protocol == RemoteProtocol.SFTP) R.string.remote_ph_user_sftp else R.string.remote_ph_user), lw, stack, if (showErrors && protocol == RemoteProtocol.SFTP && username.isBlank()) stringResource(R.string.remote_err_user_required) else null)
                            ListRowDivider()
                            FormInputRow(
                                pwdLbl, password, { password = it }, stringResource(R.string.remote_ph_pass), lw, stack,
                                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                trailing = { IconButton({ passwordVisible = !passwordVisible }, Modifier.size(AppSpace.space32)) { Icon(if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, stringResource(R.string.remote_toggle_pass_cd), tint = scheme.onSurfaceVariant, modifier = Modifier.size(AppSpace.space18)) } },
                            )
                        }
                    }
                }
            }
            item(key = "actions") {
                Column(Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = AppSpace.space20), verticalArrangement = Arrangement.spacedBy(AppSpace.space8), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                        FilledTonalButton({ if (validate()) scope.launch { testing = true; testStatus = null; testStatus = onTest(buildConfig()); testing = false } }, Modifier.weight(1f).height(AppSpace.space48), enabled = !testing, shape = AppShapes.Full) {
                            if (testing) LoadingIndicator(Modifier.size(AppSpace.space18)) else Icon(Icons.Rounded.NetworkCheck, null, Modifier.size(AppSpace.space18))
                            Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(R.string.remote_btn_test))
                        }
                        Button({ if (validate()) { onSave(buildConfig(), true); onDismiss() } }, Modifier.weight(1f).height(AppSpace.space48), shape = AppShapes.Full) { Text(stringResource(R.string.remote_btn_save_open)) }
                    }
                    TextButton({ if (validate()) { onSave(buildConfig(), false); onDismiss() } }) { Text(stringResource(R.string.remote_btn_save_only)) }
                    if (initial != null && onDelete != null) TextButton({ confirmDelete = true }, Modifier.heightIn(min = AppSizes.connectionButton)) {
                        Icon(Icons.Rounded.Delete, null, tint = AppTheme.status.destructive, modifier = Modifier.size(AppSpace.space18))
                        Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(R.string.remote_btn_delete), color = AppTheme.status.destructive)
                    }
                }
            }
        }
    }
}

@Composable
private fun FormInputRow(
    label: String, value: String, onValueChange: (String) -> Unit, placeholder: String, labelWidth: Dp, stackVertically: Boolean,
    errorText: String? = null, keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None, trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val style = AppText.BODY.style(fontFamily = AppTheme.fontFamily).copy(color = scheme.onSurface)
    val labelColor = if (errorText != null) AppTheme.status.destructive else if (stackVertically) scheme.onSurfaceVariant else scheme.onSurface
    val field: @Composable RowScope.() -> Unit = {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = AppText.BODY.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(value, onValueChange, Modifier.fillMaxWidth(), singleLine = true, textStyle = style, cursorBrush = SolidColor(scheme.primary), keyboardOptions = KeyboardOptions(keyboardType = keyboardType), visualTransformation = visualTransformation)
        }
        trailing?.let { Spacer(Modifier.width(AppSpace.space4)); it() }
    }
    Column(Modifier.fillMaxWidth().heightIn(min = AppSpace.space52).padding(horizontal = AppTheme.spacing.listInsets.leading, vertical = AppSpace.space10), verticalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
        if (stackVertically) { Text(label, style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = labelColor); Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = field) }
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(label, style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = labelColor, modifier = Modifier.width(labelWidth)); field() }
        errorText?.let { Text(it, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = AppTheme.status.destructive) }
    }
}
