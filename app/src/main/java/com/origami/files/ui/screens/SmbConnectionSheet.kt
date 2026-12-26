package com.origami.files.ui.screens

import androidx.compose.ui.res.stringResource
import com.origami.files.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Smooth full-screen remote server editor (SMB / FTP / SFTP / WebDAV).
 * Replaces ModalBottomSheet so vertical scrolling never fights sheet drag-to-dismiss.
 */
@Composable
fun SmbConnectionSheet(
    initial: SmbConnectionConfig?,
    onTest: suspend (SmbConnectionConfig) -> Result<Int>,
    onSave: (SmbConnectionConfig, Boolean) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)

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
    val listState = rememberLazyListState()

    fun defaultPortFor(proto: RemoteProtocol, https: Boolean): Int =
        if (proto == RemoteProtocol.WEBDAV && https) 443 else proto.defaultPort

    fun switchProtocol(next: RemoteProtocol) {
        if (next == protocol) return
        val currentPortInt = port.toIntOrNull()
        val wasDefaultPort = currentPortInt == null ||
            currentPortInt == 443 ||
            RemoteProtocol.entries.any { it.defaultPort == currentPortInt }
        protocol = next
        if (wasDefaultPort) {
            port = defaultPortFor(next, useHttps).toString()
        }
        if (next == RemoteProtocol.SFTP) {
            anonymous = false
        }
        testStatus = null
    }

    fun buildConfig(): SmbConnectionConfig = SmbConnectionConfig(
        id = initial?.id ?: UUID.randomUUID().toString(),
        name = name.trim(),
        host = host.trim().removeSurrounding("[", "]"),
        port = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: defaultPortFor(protocol, useHttps),
        shareName = shareName.trim().trim('/', '\\'),
        domain = if (protocol == RemoteProtocol.SMB) domain.trim() else "",
        username = if (anonymous && protocol != RemoteProtocol.SFTP) "" else username.trim(),
        password = if (anonymous && protocol != RemoteProtocol.SFTP) "" else password,
        anonymous = anonymous && protocol != RemoteProtocol.SFTP,
        protocol = protocol,
        passiveMode = passiveMode,
        useHttps = protocol == RemoteProtocol.WEBDAV && useHttps,
    )

    val hostError = if (showErrors && host.isBlank()) stringResource(R.string.remote_err_host_required) else null
    val shareError = if (showErrors && protocol == RemoteProtocol.SMB && shareName.isBlank()) {
        stringResource(R.string.remote_err_share_required)
    } else null
    val userError = if (showErrors && protocol == RemoteProtocol.SFTP && username.isBlank()) {
        stringResource(R.string.remote_err_user_required)
    } else null

    fun validateAndScroll(): Boolean {
        val hasServerErr = host.isBlank() || (protocol == RemoteProtocol.SMB && shareName.isBlank())
        val hasAuthErr = protocol == RemoteProtocol.SFTP && username.isBlank()
        if (!hasServerErr && !hasAuthErr) return true
        showErrors = true
        scope.launch {
            listState.animateScrollToItem(if (hasServerErr) 1 else 2)
        }
        return false
    }

    val protocolHint = stringResource(
        when (protocol) {
            RemoteProtocol.SMB -> R.string.remote_desc_smb
            RemoteProtocol.FTP -> R.string.remote_desc_ftp
            RemoteProtocol.SFTP -> R.string.remote_desc_sftp
            RemoteProtocol.WEBDAV -> R.string.remote_desc_webdav
        },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
        ) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                onClick = onDismiss,
                useLiveBlur = false,
            )
            Text(
                text = stringResource(if (initial == null) R.string.remote_title_add else R.string.remote_title_edit),
                style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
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
                testStatus?.let { result ->
                    val label = if (result.isSuccess) {
                        stringResource(R.string.remote_test_ok, result.getOrThrow())
                    } else {
                        result.exceptionOrNull()?.message?.take(20) ?: stringResource(R.string.remote_test_fail)
                    }
                    StatusPill(label = label, isWarning = result.isFailure)
                }
            }
        }

        // Smooth scrollable grouped form
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding(),
            contentPadding = PaddingValues(top = AppSpace.space6, bottom = AppSpace.space36),
        ) {
            // Protocol segmented switcher
            item(key = "protocol_picker") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    ProtocolSegmentedControl(
                        selected = protocol,
                        onSelect = ::switchProtocol,
                    )
                    Text(
                        text = protocolHint,
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpace.space6),
                    )
                }
            }

            // Server info section
            item(key = "server_info") {
                val aliasLabel = stringResource(R.string.remote_label_alias)
                val hostLabel = stringResource(R.string.remote_label_host)
                val portLabel = stringResource(R.string.remote_label_port)
                val shareLabel = stringResource(
                    when (protocol) {
                        RemoteProtocol.SMB -> R.string.remote_label_share
                        RemoteProtocol.WEBDAV -> R.string.remote_label_webdav_path
                        else -> R.string.remote_label_init_path
                    },
                )
                val labelStyle = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily)
                val textMeasurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val maxLabelWidthDp = remember(aliasLabel, hostLabel, portLabel, shareLabel, labelStyle, density) {
                    val maxPx = listOf(aliasLabel, hostLabel, portLabel, shareLabel)
                        .maxOf { textMeasurer.measure(it, style = labelStyle).size.width }
                    with(density) { maxPx.toDp() }
                }

                ListSectionHeader(title = stringResource(R.string.remote_section_server), topPadding = AppSpace.space18)
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val rowInnerWidth = (maxWidth - spacing.listInsets.margin * 2 - spacing.listInsets.leading * 2)
                        .coerceAtLeast(AppSpace.space72)
                    val stackVertically = maxLabelWidthDp > rowInnerWidth * 0.40f
                    val labelWidth = maxLabelWidthDp + AppSpace.space12

                    GroupedListSection {
                        GroupedFormInputRow(
                            label = aliasLabel,
                            value = name,
                            onValueChange = { name = it },
                            placeholder = stringResource(R.string.remote_ph_alias),
                            labelWidth = labelWidth,
                            stackVertically = stackVertically,
                        )
                        ListRowDivider()
                        GroupedFormInputRow(
                            label = hostLabel,
                            value = host,
                            onValueChange = { input ->
                                val parsed = SmbPathUtils.parseEndpoint(input)
                                if (parsed != null) {
                                    val nextProto = parsed.protocol ?: protocol
                                    val nextHttps = parsed.useHttps ?: useHttps
                                    parsed.protocol?.let { switchProtocol(it) }
                                    if (parsed.useHttps != null) {
                                        useHttps = parsed.useHttps
                                    }
                                    host = parsed.host
                                    port = (parsed.port ?: defaultPortFor(nextProto, nextHttps)).toString()
                                    parsed.shareName?.let { shareName = it }
                                } else {
                                    host = input
                                }
                            },
                            placeholder = stringResource(
                                when (protocol) {
                                    RemoteProtocol.SMB -> R.string.remote_ph_host_smb
                                    RemoteProtocol.FTP -> R.string.remote_ph_host_ftp
                                    RemoteProtocol.SFTP -> R.string.remote_ph_host_sftp
                                    RemoteProtocol.WEBDAV -> R.string.remote_ph_host_webdav
                                },
                            ),
                            labelWidth = labelWidth,
                            stackVertically = stackVertically,
                            errorText = hostError,
                        )
                        ListRowDivider()
                        GroupedFormInputRow(
                            label = portLabel,
                            value = port,
                            onValueChange = { port = it.filter(Char::isDigit).take(5) },
                            placeholder = defaultPortFor(protocol, useHttps).toString(),
                            keyboardType = KeyboardType.Number,
                            labelWidth = labelWidth,
                            stackVertically = stackVertically,
                        )
                        ListRowDivider()
                        GroupedFormInputRow(
                            label = shareLabel,
                            value = shareName,
                            onValueChange = { shareName = it },
                            placeholder = stringResource(
                                when (protocol) {
                                    RemoteProtocol.SMB -> R.string.remote_ph_share_smb
                                    RemoteProtocol.FTP -> R.string.remote_ph_path_ftp
                                    RemoteProtocol.SFTP -> R.string.remote_ph_path_sftp
                                    RemoteProtocol.WEBDAV -> R.string.remote_ph_path_webdav
                                },
                            ),
                            labelWidth = labelWidth,
                            stackVertically = stackVertically,
                            errorText = shareError,
                        )
                    }
                }
            }

            // Connection & auth section
            item(key = "auth_info") {
                val domainLabel = stringResource(R.string.remote_label_domain)
                val userLabel = stringResource(R.string.remote_label_user)
                val passLabel = stringResource(R.string.remote_label_pass)
                val labelStyle = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily)
                val textMeasurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val maxLabelWidthDp = remember(domainLabel, userLabel, passLabel, protocol, labelStyle, density) {
                    val visibleLabels = buildList {
                        if (protocol == RemoteProtocol.SMB) add(domainLabel)
                        add(userLabel)
                        add(passLabel)
                    }
                    val maxPx = visibleLabels.maxOf { textMeasurer.measure(it, style = labelStyle).size.width }
                    with(density) { maxPx.toDp() }
                }

                ListSectionHeader(title = stringResource(R.string.remote_section_auth), topPadding = AppSpace.space22)
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val rowInnerWidth = (maxWidth - spacing.listInsets.margin * 2 - spacing.listInsets.leading * 2)
                        .coerceAtLeast(AppSpace.space72)
                    val stackVertically = maxLabelWidthDp > rowInnerWidth * 0.40f
                    val labelWidth = maxLabelWidthDp + AppSpace.space12

                    GroupedListSection {
                        var needsDivider = false

                        if (protocol == RemoteProtocol.WEBDAV) {
                            GroupedFormSwitchRow(
                                title = stringResource(R.string.remote_https_title),
                                subtitle = stringResource(R.string.remote_https_sub),
                                checked = useHttps,
                                onCheckedChange = { enabled ->
                                    val currentPortInt = port.toIntOrNull()
                                    if (currentPortInt == null || currentPortInt == 80 || currentPortInt == 443) {
                                        port = if (enabled) "443" else "80"
                                    }
                                    useHttps = enabled
                                    testStatus = null
                                },
                            )
                            needsDivider = true
                        }

                        if (protocol != RemoteProtocol.SFTP) {
                            if (needsDivider) ListRowDivider()
                            GroupedFormSwitchRow(
                                title = stringResource(R.string.remote_anon_title),
                                subtitle = stringResource(R.string.remote_anon_sub),
                                checked = anonymous,
                                onCheckedChange = { anonymous = it },
                            )
                            needsDivider = true
                        }

                        if (protocol == RemoteProtocol.FTP) {
                            if (needsDivider) ListRowDivider()
                            GroupedFormSwitchRow(
                                title = stringResource(R.string.remote_pasv_title),
                                subtitle = stringResource(R.string.remote_pasv_sub),
                                checked = passiveMode,
                                onCheckedChange = { passiveMode = it },
                            )
                            needsDivider = true
                        }

                        if (!anonymous || protocol == RemoteProtocol.SFTP) {
                            if (protocol == RemoteProtocol.SMB) {
                                if (needsDivider) ListRowDivider()
                                GroupedFormInputRow(
                                    label = domainLabel,
                                    value = domain,
                                    onValueChange = { domain = it },
                                    placeholder = stringResource(R.string.remote_ph_domain),
                                    labelWidth = labelWidth,
                                    stackVertically = stackVertically,
                                )
                                needsDivider = true
                            }
                            if (needsDivider) ListRowDivider()
                            GroupedFormInputRow(
                                label = userLabel,
                                value = username,
                                onValueChange = { username = it },
                                placeholder = stringResource(if (protocol == RemoteProtocol.SFTP) R.string.remote_ph_user_sftp else R.string.remote_ph_user),
                                labelWidth = labelWidth,
                                stackVertically = stackVertically,
                                errorText = userError,
                            )
                            ListRowDivider()
                            GroupedFormInputRow(
                                label = passLabel,
                                value = password,
                                onValueChange = { password = it },
                                placeholder = stringResource(R.string.remote_ph_pass),
                                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                labelWidth = labelWidth,
                                stackVertically = stackVertically,
                                trailing = {
                                    IconButton(
                                        onClick = { passwordVisible = !passwordVisible },
                                        modifier = Modifier.size(AppSpace.space32),
                                    ) {
                                        Icon(
                                            imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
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

            // Action buttons
            item(key = "actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin)
                        .padding(top = AppSpace.space24),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        FilledTonalButton(
                            enabled = !testing,
                            onClick = {
                                if (!validateAndScroll()) return@FilledTonalButton
                                scope.launch {
                                    testing = true
                                    testStatus = null
                                    testStatus = onTest(buildConfig())
                                    testing = false
                                }
                            },
                            shape = AppShapes.Full,
                            modifier = Modifier
                                .weight(1f)
                                .height(AppSpace.space48),
                        ) {
                            if (testing) {
                                LoadingIndicator(modifier = Modifier.size(AppSpace.space18))
                            } else {
                                Icon(Icons.Rounded.NetworkCheck, null, modifier = Modifier.size(AppSpace.space18))
                            }
                            Spacer(Modifier.width(AppSpace.space6))
                            Text(stringResource(R.string.remote_btn_test))
                        }

                        Button(
                            onClick = {
                                if (!validateAndScroll()) return@Button
                                onSave(buildConfig(), true)
                                onDismiss()
                            },
                            shape = AppShapes.Full,
                            modifier = Modifier
                                .weight(1f)
                                .height(AppSpace.space48),
                        ) {
                            Text(stringResource(R.string.remote_btn_save_open))
                        }
                    }

                    TextButton(
                        onClick = {
                            if (!validateAndScroll()) return@TextButton
                            onSave(buildConfig(), false)
                            onDismiss()
                        },
                    ) {
                        Text(stringResource(R.string.remote_btn_save_only))
                    }

                    if (initial != null && onDelete != null) {
                        TextButton(
                            onClick = {
                                onDelete(initial.id)
                                onDismiss()
                            },
                            modifier = Modifier.heightIn(min = AppSizes.connectionButton),
                        ) {
                            Icon(
                                Icons.Rounded.Delete,
                                null,
                                tint = AppTheme.status.destructive,
                                modifier = Modifier.size(AppSpace.space18),
                            )
                            Spacer(Modifier.width(AppSpace.space6))
                            Text(
                                stringResource(R.string.remote_btn_delete),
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
private fun ProtocolSegmentedControl(
    selected: RemoteProtocol,
    onSelect: (RemoteProtocol) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val density = LocalDensity.current
    val items = RemoteProtocol.entries
    val selectedIndex = items.indexOf(selected).coerceAtLeast(0)
    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = AppSprings.navLensTravel(),
        label = "protoIndex",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(AppSpace.space52)
            .clip(AppShapes.ListGroup)
            .background(currentSurfaceColor(SurfaceLevel.INSET))
            .padding(AppSpace.space8),
    ) {
        val segWidth = maxWidth / items.size
        val segWidthPx = with(density) { segWidth.toPx() }
        Box(
            modifier = Modifier
                .width(segWidth)
                .fillMaxHeight()
                .graphicsLayer { translationX = animatedIndex * segWidthPx }
                .clip(AppShapes.Full)
                .background(currentSurfaceColor(SurfaceLevel.CARD)),
        )
        Row(modifier = Modifier.fillMaxSize()) {
            items.forEach { proto ->
                val isActive = proto == selected
                val textColor by animateColorAsState(
                    targetValue = if (isActive) scheme.primary else scheme.onSurfaceVariant,
                    animationSpec = tween(AppDurations.SHORT_MS),
                    label = "protoColor",
                )
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onSelect(proto) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = proto.label,
                        style = AppText.FOOTNOTE.style(
                            emphasized = isActive,
                            fontFamily = AppTheme.fontFamily,
                        ),
                        color = textColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupedFormInputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    labelWidth: androidx.compose.ui.unit.Dp = AppSizes.connectionLabel,
    stackVertically: Boolean = false,
    errorText: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val textStyle = AppText.BODY.style(fontFamily = AppTheme.fontFamily).copy(color = scheme.onSurface)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AppSpace.space52)
            .padding(horizontal = spacing.listInsets.leading, vertical = AppSpace.space10),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
    ) {
        if (stackVertically) {
            Text(
                text = label,
                style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = if (errorText != null) scheme.error else scheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = textStyle,
                        cursorBrush = SolidColor(scheme.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                        visualTransformation = visualTransformation,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (trailing != null) {
                    Spacer(Modifier.width(AppSpace.space4))
                    trailing()
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = if (errorText != null) scheme.error else scheme.onSurface,
                    modifier = Modifier.width(labelWidth),
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = textStyle,
                        cursorBrush = SolidColor(scheme.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                        visualTransformation = visualTransformation,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (trailing != null) {
                    Spacer(Modifier.width(AppSpace.space4))
                    trailing()
                }
            }
        }
        if (errorText != null) {
            Text(
                text = errorText,
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = scheme.error,
            )
        }
    }
}

@Composable
private fun GroupedFormSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AppSpace.space56)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = spacing.listInsets.leading, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )
            Text(
                text = subtitle,
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(AppSpace.space12))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
