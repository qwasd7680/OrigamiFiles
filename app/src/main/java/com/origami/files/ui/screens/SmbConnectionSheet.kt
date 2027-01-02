package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.byValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.runtime.key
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
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismSwitchRow
import com.origami.files.ui.components.Segment
import com.origami.files.ui.components.SegmentedPicker
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.components.rememberSyncedTextFieldState
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val PortInput = InputTransformation.byValue { _, text ->
    text.filter(Char::isDigit).take(5)
}

private class ConnectionTest(private val scope: CoroutineScope) {
    var running by mutableStateOf(false)
        private set
    var result by mutableStateOf<Result<Int>?>(null)
        private set

    fun run(block: suspend () -> Result<Int>) {
        if (running) return
        running = true
        result = null
        scope.launch {
            try {
                result = block()
            } finally {
                running = false
            }
        }
    }
}

/** Full-screen editor hosted by the app’s animated connection overlay. */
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
    // A connection result belongs to these exact inputs, never to a later edit.
    // Leaving the key cancels the old request and gives retries a fresh state.
    val test = key(protocol, host, port, shareName, domain, anonymous, passiveMode, useHttps, username, password) {
        val testScope = rememberCoroutineScope()
        remember { ConnectionTest(testScope) }
    }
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

    val scheme = AppTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val margin = AppTheme.spacing.listInsets.margin
        val lead = AppTheme.spacing.listInsets.leading
        val labelStyle = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily)
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current

        Row(
            modifier = Modifier
                .widthIn(max = AppSizes.formMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = margin, vertical = AppSpace.space10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                onClick = onDismiss,
            )
            Text(
                text = stringResource(if (initial == null) R.string.remote_title_add else R.string.remote_title_edit),
                style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 2,
                autoSize = TextAutoSize.StepBased(AppText.HEADLINE.size, AppText.PAGE_TITLE.size),
                modifier = Modifier.weight(1f),
            )
        }
        AnimatedVisibility(
            visible = test.result != null,
            enter = fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
            exit = fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
        ) {
            test.result?.let { result ->
                val label = if (result.isSuccess) {
                    stringResource(R.string.remote_test_ok, result.getOrThrow())
                } else {
                    stringResource(R.string.remote_test_fail)
                }
                StatusPill(
                    label = label,
                    isWarning = result.isFailure,
                    modifier = Modifier.padding(bottom = AppSpace.space6),
                )
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = AppSizes.formMaxWidth)
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(top = AppSpace.space6, bottom = AppSpace.space28),
        ) {
            item(key = "protocol_picker") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = margin),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    SegmentedPicker(
                        options = RemoteProtocol.entries.map { Segment(it, it.label) },
                        selected = protocol,
                        onSelect = ::switchProto,
                    )
                    val descRes = when (protocol) {
                        RemoteProtocol.SMB -> R.string.remote_desc_smb
                        RemoteProtocol.FTP -> R.string.remote_desc_ftp
                        RemoteProtocol.SFTP -> R.string.remote_desc_sftp
                        RemoteProtocol.WEBDAV -> R.string.remote_desc_webdav
                    }
                    Text(
                        text = stringResource(descRes),
                        modifier = Modifier.padding(horizontal = AppSpace.space6),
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
                    val lw = maxW + AppSpace.space12
                    val stack = AppTheme.spacing.compactLabels || lw > (maxWidth - margin * 2 - lead * 2) * 0.40f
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
                                } else {
                                    host = input
                                }
                            },
                            placeholder = hostPh,
                            keyboardType = KeyboardType.Uri,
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
                    val lw = maxW + AppSpace.space12
                    val stack = AppTheme.spacing.compactLabels || lw > (maxWidth - margin * 2 - lead * 2) * 0.40f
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
                    test.result?.exceptionOrNull()?.message?.takeIf(String::isNotBlank)?.let { message ->
                        Text(
                            text = message,
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                            color = AppTheme.status.destructive,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpace.space6),
                        )
                    }
                    val testLabel = stringResource(R.string.remote_btn_test)
                    val saveLabel = stringResource(R.string.remote_btn_save_open)
                    val buttonStyle = AppText.CALLOUT.style(emphasized = true, fontFamily = AppTheme.fontFamily)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val testWidth = measurer.measure(testLabel, buttonStyle, softWrap = false).size.width
                        val saveWidth = measurer.measure(saveLabel, buttonStyle, softWrap = false).size.width
                        val needed = with(density) { maxOf(testWidth.toDp() + AppSpace.space24, saveWidth.toDp()) }
                        val stack = (maxWidth - AppSpace.space10) / 2 < needed + AppSpace.space32
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            maxItemsInEachRow = if (stack) 1 else 2,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    validatedConfig()?.let { config ->
                                        test.run { onTest(config) }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = AppSpace.space48),
                                contentPadding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space10),
                                enabled = !test.running,
                                shape = AppShapes.Full,
                            ) {
                                if (test.running) {
                                    LoadingIndicator(modifier = Modifier.size(AppSpace.space18))
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.NetworkCheck,
                                        contentDescription = null,
                                        modifier = Modifier.size(AppSpace.space18),
                                    )
                                }
                                Spacer(Modifier.width(AppSpace.space6))
                                Text(testLabel, style = buttonStyle)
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
                                    .heightIn(min = AppSpace.space48),
                                contentPadding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space10),
                                shape = AppShapes.Full,
                            ) {
                                Text(saveLabel, style = buttonStyle)
                            }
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
                    color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = if (stackVertically) 2 else 1,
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
