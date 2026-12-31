package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.byValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.origami.files.R
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.PrismSwitchRow
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.components.rememberSyncedTextFieldState
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import java.util.UUID
import kotlinx.coroutines.launch

private val PortInput = InputTransformation.byValue { _, text ->
    text.filter(Char::isDigit).take(5)
}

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
    var useHttps by remember(initial?.id) {
        mutableStateOf(initial?.takeIf { it.protocol == RemoteProtocol.WEBDAV }?.useHttps ?: true)
    }
    var username by remember(initial?.id) { mutableStateOf(initial?.username ?: "") }
    var password by remember(initial?.id) { mutableStateOf(initial?.password ?: "") }
    var passwordVisible by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Result<Int>?>(null) }
    var showErrors by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val requiresHttps = protocol == RemoteProtocol.WEBDAV && !useHttps && !anonymous

    fun switchProto(next: RemoteProtocol) {
        if (next == protocol) return
        if (port.isEmpty() || port.toIntOrNull() == protocol.defaultPort(useHttps)) {
            port = next.defaultPort(useHttps).toString()
        }
        protocol = next
        if (next == RemoteProtocol.SFTP) anonymous = false
        testStatus = null
    }

    fun resolvedPort(): Int? = if (port.isEmpty()) {
        protocol.defaultPort(useHttps)
    } else {
        port.toIntOrNull()?.takeIf { it in 1..65535 }
    }

    fun validatedConfig(): SmbConnectionConfig? {
        val number = resolvedPort()
        val serverError = host.isBlank() || (protocol == RemoteProtocol.SMB && shareName.isBlank())
        if (number == null || serverError || requiresHttps || (protocol == RemoteProtocol.SFTP && username.isBlank())) {
            showErrors = true
            scope.launch { listState.animateScrollToItem(if (number == null || serverError) 1 else 2) }
            return null
        }
        val effectiveAnonymous = anonymous && protocol != RemoteProtocol.SFTP
        return SmbConnectionConfig(
            id = initial?.id ?: UUID.randomUUID().toString(),
            name = name.trim(),
            host = host.trim().removeSurrounding("[", "]"),
            port = number,
            shareName = shareName.trim().trim('/', '\\'),
            domain = if (protocol == RemoteProtocol.SMB) domain.trim() else "",
            username = if (effectiveAnonymous) "" else username.trim(),
            password = if (effectiveAnonymous) "" else password,
            anonymous = effectiveAnonymous,
            protocol = protocol,
            passiveMode = passiveMode,
            useHttps = protocol == RemoteProtocol.WEBDAV && useHttps,
        )
    }

    if (confirmDelete && initial != null && onDelete != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.remote_btn_delete),
            message = name.ifBlank { host },
            onConfirm = {
                confirmDelete = false
                onDelete(initial.id)
                onDismiss()
            },
            onDismiss = { confirmDelete = false },
        )
    }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        val margin = AppTheme.spacing.listInsets.margin
        val lead = AppTheme.spacing.listInsets.leading
        val labelStyle = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily)
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = margin, vertical = AppSpace.space8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
        ) {
            Text(
                text = stringResource(if (initial == null) R.string.remote_title_add else R.string.remote_title_edit),
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            AnimatedVisibility(
                visible = testStatus != null,
                enter = fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                exit = fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            ) {
                testStatus?.let { r ->
                    val statusLabel = if (r.isSuccess) {
                        stringResource(R.string.remote_test_ok, r.getOrThrow())
                    } else {
                        r.exceptionOrNull()?.message?.take(20) ?: stringResource(R.string.remote_test_fail)
                    }
                    StatusPill(label = statusLabel, isWarning = r.isFailure)
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
            contentPadding = PaddingValues(top = AppSpace.space6, bottom = AppSpace.space28),
        ) {
            item(key = "protocol_picker") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = margin),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        RemoteProtocol.entries.forEach { p ->
                            PillChip(
                                label = p.label,
                                selected = p == protocol,
                                onClick = { switchProto(p) },
                            )
                        }
                    }
                    val descRes = when (protocol) {
                        RemoteProtocol.SMB -> R.string.remote_desc_smb
                        RemoteProtocol.FTP -> R.string.remote_desc_ftp
                        RemoteProtocol.SFTP -> R.string.remote_desc_sftp
                        RemoteProtocol.WEBDAV -> R.string.remote_desc_webdav
                    }
                    Text(
                        text = stringResource(descRes),
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            item(key = "server_info") {
                val pathLabelRes = when (protocol) {
                    RemoteProtocol.SMB -> R.string.remote_label_share
                    RemoteProtocol.WEBDAV -> R.string.remote_label_webdav_path
                    else -> R.string.remote_label_init_path
                }
                val labels = listOf(
                    stringResource(R.string.remote_label_alias),
                    stringResource(R.string.remote_label_host),
                    stringResource(R.string.remote_label_port),
                    stringResource(pathLabelRes),
                )
                val maxW = remember(labels, labelStyle, density) {
                    with(density) { labels.maxOf { measurer.measure(it, labelStyle).size.width }.toDp() }
                }
                ListSectionHeader(stringResource(R.string.remote_section_server), topPadding = AppSpace.space16)
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stack = maxW > (maxWidth - margin * 2 - lead * 2).coerceAtLeast(AppSpace.space72) * 0.40f
                    val lw = maxW + AppSpace.space12
                    val hostPhRes = when (protocol) {
                        RemoteProtocol.SMB -> R.string.remote_ph_host_smb
                        RemoteProtocol.FTP -> R.string.remote_ph_host_ftp
                        RemoteProtocol.SFTP -> R.string.remote_ph_host_sftp
                        RemoteProtocol.WEBDAV -> R.string.remote_ph_host_webdav
                    }
                    val sharePhRes = when (protocol) {
                        RemoteProtocol.SMB -> R.string.remote_ph_share_smb
                        RemoteProtocol.FTP -> R.string.remote_ph_path_ftp
                        RemoteProtocol.SFTP -> R.string.remote_ph_path_sftp
                        RemoteProtocol.WEBDAV -> R.string.remote_ph_path_webdav
                    }
                    val hostPh = stringResource(hostPhRes)
                    val sharePh = stringResource(sharePhRes)
                    GroupedListSection {
                        FormInputRow(
                            label = labels[0],
                            value = name,
                            onValueChange = { name = it },
                            placeholder = stringResource(R.string.remote_ph_alias),
                            labelWidth = lw,
                            stackVertically = stack,
                        )
                        ListRowDivider()
                        FormInputRow(
                            label = labels[1],
                            value = host,
                            onValueChange = { input ->
                                val parsed = SmbPathUtils.parseEndpoint(input)
                                if (parsed != null) {
                                    parsed.protocol?.let(::switchProto)
                                    parsed.useHttps?.let { useHttps = it }
                                    host = parsed.host
                                    port = (parsed.port ?: protocol.defaultPort(useHttps)).toString()
                                    parsed.shareName?.let { shareName = it }
                                    testStatus = null
                                } else {
                                    host = input
                                }
                            },
                            placeholder = hostPh,
                            labelWidth = lw,
                            stackVertically = stack,
                            errorText = if (showErrors && host.isBlank()) {
                                stringResource(R.string.remote_err_host_required)
                            } else {
                                null
                            },
                        )
                        ListRowDivider()
                        FormInputRow(
                            label = labels[2],
                            value = port,
                            onValueChange = { port = it },
                            inputTransformation = PortInput,
                            placeholder = protocol.defaultPort(useHttps).toString(),
                            labelWidth = lw,
                            stackVertically = stack,
                            keyboardType = KeyboardType.Number,
                            errorText = if (showErrors && resolvedPort() == null) {
                                stringResource(R.string.remote_err_port_range)
                            } else {
                                null
                            },
                        )
                        ListRowDivider()
                        FormInputRow(
                            label = labels[3],
                            value = shareName,
                            onValueChange = { shareName = it },
                            placeholder = sharePh,
                            labelWidth = lw,
                            stackVertically = stack,
                            errorText = if (showErrors && protocol == RemoteProtocol.SMB && shareName.isBlank()) {
                                stringResource(R.string.remote_err_share_required)
                            } else {
                                null
                            },
                        )
                    }
                }
            }
            item(key = "auth_info") {
                val domLbl = stringResource(R.string.remote_label_domain)
                val usrLbl = stringResource(R.string.remote_label_user)
                val pwdLbl = stringResource(R.string.remote_label_pass)
                val maxW = remember(domLbl, usrLbl, pwdLbl, protocol, labelStyle, density) {
                    val activeLabels = if (protocol == RemoteProtocol.SMB) {
                        listOf(domLbl, usrLbl, pwdLbl)
                    } else {
                        listOf(usrLbl, pwdLbl)
                    }
                    with(density) { activeLabels.maxOf { measurer.measure(it, labelStyle).size.width }.toDp() }
                }
                ListSectionHeader(stringResource(R.string.remote_section_auth), topPadding = AppSpace.space18)
                if (requiresHttps) {
                    Text(
                        text = stringResource(R.string.err_webdav_https_required),
                        color = AppTheme.status.destructive,
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        modifier = Modifier.padding(horizontal = margin, vertical = AppSpace.space8),
                    )
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stack = maxW > (maxWidth - margin * 2 - lead * 2).coerceAtLeast(AppSpace.space72) * 0.40f
                    val lw = maxW + AppSpace.space12
                    GroupedListSection {
                        var hasPreviousRow = false
                        @Composable
                        fun sep() {
                            if (hasPreviousRow) ListRowDivider()
                            hasPreviousRow = true
                        }
                        if (protocol == RemoteProtocol.WEBDAV) {
                            sep()
                            PrismSwitchRow(
                                title = stringResource(R.string.remote_https_title),
                                checked = useHttps,
                                onCheckedChange = { on ->
                                    if (port.isEmpty() || port.toIntOrNull() == protocol.defaultPort(useHttps)) {
                                        port = protocol.defaultPort(on).toString()
                                    }
                                    useHttps = on
                                    testStatus = null
                                },
                                subtitle = stringResource(
                                    if (useHttps) R.string.remote_https_sub else R.string.remote_http_sub,
                                ),
                            )
                        }
                        if (protocol != RemoteProtocol.SFTP) {
                            sep()
                            PrismSwitchRow(
                                title = stringResource(R.string.remote_anon_title),
                                checked = anonymous,
                                onCheckedChange = {
                                    anonymous = it
                                    testStatus = null
                                },
                                subtitle = stringResource(R.string.remote_anon_sub),
                            )
                        }
                        if (protocol == RemoteProtocol.FTP) {
                            sep()
                            PrismSwitchRow(
                                title = stringResource(R.string.remote_pasv_title),
                                checked = passiveMode,
                                onCheckedChange = { passiveMode = it },
                                subtitle = stringResource(R.string.remote_pasv_sub),
                            )
                        }
                        if (!anonymous || protocol == RemoteProtocol.SFTP) {
                            if (protocol == RemoteProtocol.SMB) {
                                sep()
                                FormInputRow(
                                    label = domLbl,
                                    value = domain,
                                    onValueChange = { domain = it },
                                    placeholder = stringResource(R.string.remote_ph_domain),
                                    labelWidth = lw,
                                    stackVertically = stack,
                                )
                            }
                            sep()
                            FormInputRow(
                                label = usrLbl,
                                value = username,
                                onValueChange = { username = it },
                                placeholder = stringResource(
                                    if (protocol == RemoteProtocol.SFTP) {
                                        R.string.remote_ph_user_sftp
                                    } else {
                                        R.string.remote_ph_user
                                    },
                                ),
                                labelWidth = lw,
                                stackVertically = stack,
                                errorText = if (showErrors && protocol == RemoteProtocol.SFTP && username.isBlank()) {
                                    stringResource(R.string.remote_err_user_required)
                                } else {
                                    null
                                },
                            )
                            ListRowDivider()
                            FormInputRow(
                                label = pwdLbl,
                                value = password,
                                onValueChange = { password = it },
                                placeholder = stringResource(R.string.remote_ph_pass),
                                labelWidth = lw,
                                stackVertically = stack,
                                isPassword = true,
                                passwordVisible = passwordVisible,
                                trailing = {
                                    IconButton(
                                        onClick = { passwordVisible = !passwordVisible },
                                        modifier = Modifier.size(AppSpace.space32),
                                    ) {
                                        Icon(
                                            imageVector = if (passwordVisible) {
                                                Icons.Rounded.VisibilityOff
                                            } else {
                                                Icons.Rounded.Visibility
                                            },
                                            contentDescription = stringResource(R.string.remote_toggle_pass_cd),
                                            tint = scheme.onSurfaceVariant,
                                            modifier = Modifier.size(AppSpace.space18),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
            item(key = "actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = margin)
                        .padding(top = AppSpace.space20),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                validatedConfig()?.let { config ->
                                    scope.launch {
                                        testing = true
                                        testStatus = null
                                        testStatus = onTest(config)
                                        testing = false
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(AppSpace.space48),
                            enabled = !testing,
                            shape = AppShapes.Full,
                        ) {
                            if (testing) {
                                LoadingIndicator(modifier = Modifier.size(AppSpace.space18))
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.NetworkCheck,
                                    contentDescription = null,
                                    modifier = Modifier.size(AppSpace.space18),
                                )
                            }
                            Spacer(Modifier.width(AppSpace.space6))
                            Text(stringResource(R.string.remote_btn_test))
                        }
                        Button(
                            onClick = {
                                validatedConfig()?.let { config ->
                                    onSave(config, true)
                                    onDismiss()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(AppSpace.space48),
                            shape = AppShapes.Full,
                        ) {
                            Text(stringResource(R.string.remote_btn_save_open))
                        }
                    }
                    TextButton(
                        onClick = {
                            validatedConfig()?.let { config ->
                                onSave(config, false)
                                onDismiss()
                            }
                        },
                    ) {
                        Text(stringResource(R.string.remote_btn_save_only))
                    }
                    if (initial != null && onDelete != null) {
                        TextButton(
                            onClick = { confirmDelete = true },
                            modifier = Modifier.heightIn(min = AppSizes.connectionButton),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = null,
                                tint = AppTheme.status.destructive,
                                modifier = Modifier.size(AppSpace.space18),
                            )
                            Spacer(Modifier.width(AppSpace.space6))
                            Text(
                                text = stringResource(R.string.remote_btn_delete),
                                color = AppTheme.status.destructive,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FormInputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    labelWidth: Dp,
    stackVertically: Boolean,
    errorText: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    inputTransformation: InputTransformation? = null,
    isPassword: Boolean = false,
    passwordVisible: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val style = AppText.BODY.style(fontFamily = AppTheme.fontFamily).copy(color = scheme.onSurface)
    val labelColor = when {
        errorText != null -> AppTheme.status.destructive
        stackVertically -> scheme.onSurfaceVariant
        else -> scheme.onSurface
    }
    val fieldState = rememberSyncedTextFieldState(value = value, onValueChange = onValueChange)
    val field: @Composable RowScope.() -> Unit = {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isPassword) {
                BasicSecureTextField(
                    state = fieldState,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = style,
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    textObfuscationMode = if (passwordVisible) {
                        TextObfuscationMode.Visible
                    } else {
                        TextObfuscationMode.Hidden
                    },
                )
            } else {
                BasicTextField(
                    state = fieldState,
                    inputTransformation = inputTransformation,
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = style,
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                )
            }
        }
        trailing?.let {
            Spacer(Modifier.width(AppSpace.space4))
            it()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AppSpace.space52)
            .padding(horizontal = AppTheme.spacing.listInsets.leading, vertical = AppSpace.space10),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
    ) {
        if (stackVertically) {
            Text(
                text = label,
                style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = labelColor,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                content = field,
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = labelColor,
                    modifier = Modifier.width(labelWidth),
                )
                field()
            }
        }
        errorText?.let {
            Text(
                text = it,
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = AppTheme.status.destructive,
            )
        }
    }
}
