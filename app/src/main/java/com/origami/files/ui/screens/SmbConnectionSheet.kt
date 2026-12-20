package com.origami.files.ui.screens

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Smooth full-screen remote server editor (SMB / FTP / SFTP).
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
    var username by remember(initial?.id) { mutableStateOf(initial?.username ?: "") }
    var password by remember(initial?.id) { mutableStateOf(initial?.password ?: "") }
    var passwordVisible by remember { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun switchProtocol(next: RemoteProtocol) {
        if (next == protocol) return
        val currentPortInt = port.toIntOrNull()
        val wasDefaultPort = currentPortInt == null || RemoteProtocol.entries.any { it.defaultPort == currentPortInt }
        protocol = next
        if (wasDefaultPort) {
            port = next.defaultPort.toString()
        }
        if (next == RemoteProtocol.SFTP) {
            anonymous = false
        }
        testStatus = null
    }

    fun buildConfig(): SmbConnectionConfig = SmbConnectionConfig(
        id = initial?.id ?: UUID.randomUUID().toString(),
        name = name.trim(),
        host = host.trim(),
        port = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: protocol.defaultPort,
        shareName = shareName.trim().trim('/', '\\'),
        domain = if (protocol == RemoteProtocol.SMB) domain.trim() else "",
        username = if (anonymous && protocol != RemoteProtocol.SFTP) "" else username.trim(),
        password = if (anonymous && protocol != RemoteProtocol.SFTP) "" else password,
        anonymous = anonymous && protocol != RemoteProtocol.SFTP,
        protocol = protocol,
        passiveMode = passiveMode,
    )

    val isValid = host.isNotBlank() && (protocol != RemoteProtocol.SMB || shareName.isNotBlank()) &&
        (protocol != RemoteProtocol.SFTP || username.isNotBlank())

    val protocolHint = when (protocol) {
        RemoteProtocol.SMB -> "SMB2/3 局域网共享 · 图片免下载内存直连预览"
        RemoteProtocol.FTP -> "FTP 文件传输协议 · 支持被动/主动模式"
        RemoteProtocol.SFTP -> "SFTP SSH 加密传输 · 并发读取缩略图与大图"
    }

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
                .padding(horizontal = spacing.listInsets.margin, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                onClick = onDismiss,
                useLiveBlur = false,
            )
            Text(
                text = if (initial == null) "添加远程服务器" else "编辑远程服务器",
                style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            AnimatedVisibility(
                visible = testStatus != null,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(140)),
            ) {
                testStatus?.let { (ok, label) ->
                    StatusPill(label = label, isWarning = !ok)
                }
            }
        }

        // Smooth scrollable grouped form
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
        ) {
            // Protocol segmented switcher
            item(key = "protocol_picker") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProtocolSegmentedControl(
                        selected = protocol,
                        onSelect = ::switchProtocol,
                    )
                    Text(
                        text = protocolHint,
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }

            // Server info section
            item(key = "server_info") {
                ListSectionHeader(title = "服务器信息", topPadding = 18.dp)
                GroupedListSection {
                    GroupedFormInputRow(
                        label = "别名",
                        value = name,
                        onValueChange = { name = it },
                        placeholder = "可选，例如：家庭 NAS",
                    )
                    ListRowDivider()
                    GroupedFormInputRow(
                        label = "主机 / IP",
                        value = host,
                        onValueChange = { input ->
                            val parsed = SmbPathUtils.parseEndpoint(input)
                            if (parsed != null) {
                                parsed.protocol?.let { switchProtocol(it) }
                                host = parsed.host
                                parsed.port?.let { port = it.toString() }
                                parsed.shareName?.let { shareName = it }
                            } else {
                                host = input
                            }
                        },
                        placeholder = when (protocol) {
                            RemoteProtocol.SMB -> "192.168.1.100 或 \\\\IP\\共享名"
                            RemoteProtocol.FTP -> "192.168.1.100 或 ftp://IP/目录"
                            RemoteProtocol.SFTP -> "192.168.1.100 或 sftp://IP/目录"
                        },
                    )
                    ListRowDivider()
                    GroupedFormInputRow(
                        label = "端口",
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5) },
                        placeholder = protocol.defaultPort.toString(),
                        keyboardType = KeyboardType.Number,
                    )
                    ListRowDivider()
                    GroupedFormInputRow(
                        label = if (protocol == RemoteProtocol.SMB) "共享名" else "初始路径",
                        value = shareName,
                        onValueChange = { shareName = it },
                        placeholder = when (protocol) {
                            RemoteProtocol.SMB -> "必填，例如：Photos"
                            RemoteProtocol.FTP -> "可选，默认根目录 /"
                            RemoteProtocol.SFTP -> "可选，例如：/home/user"
                        },
                    )
                }
            }

            // Connection & auth section
            item(key = "auth_info") {
                ListSectionHeader(title = "连接与认证", topPadding = 22.dp)
                GroupedListSection {
                    var needsDivider = false

                    if (protocol != RemoteProtocol.SFTP) {
                        GroupedFormSwitchRow(
                            title = "匿名访问",
                            subtitle = "不使用账号密码连接",
                            checked = anonymous,
                            onCheckedChange = { anonymous = it },
                        )
                        needsDivider = true
                    }

                    if (protocol == RemoteProtocol.FTP) {
                        if (needsDivider) ListRowDivider()
                        GroupedFormSwitchRow(
                            title = "被动模式（PASV）",
                            subtitle = "兼容大多数路由器与 NAS，推荐开启",
                            checked = passiveMode,
                            onCheckedChange = { passiveMode = it },
                        )
                        needsDivider = true
                    }

                    if (!anonymous || protocol == RemoteProtocol.SFTP) {
                        if (protocol == RemoteProtocol.SMB) {
                            if (needsDivider) ListRowDivider()
                            GroupedFormInputRow(
                                label = "域（可选）",
                                value = domain,
                                onValueChange = { domain = it },
                                placeholder = "WORKGROUP",
                            )
                            needsDivider = true
                        }
                        if (needsDivider) ListRowDivider()
                        GroupedFormInputRow(
                            label = "用户名",
                            value = username,
                            onValueChange = { username = it },
                            placeholder = if (protocol == RemoteProtocol.SFTP) "必填，例如：root" else "输入账号",
                        )
                        ListRowDivider()
                        GroupedFormInputRow(
                            label = "密码",
                            value = password,
                            onValueChange = { password = it },
                            placeholder = "输入密码",
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailing = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "切换密码可见性",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            },
                        )
                    }
                }
            }

            // Action buttons
            item(key = "actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin)
                        .padding(top = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            enabled = isValid && !testing,
                            onClick = {
                                scope.launch {
                                    testing = true
                                    testStatus = null
                                    onTest(buildConfig())
                                        .onSuccess { count -> testStatus = true to "已连通（$count 项）" }
                                        .onFailure { err -> testStatus = false to (err.message?.take(20) ?: "连接失败") }
                                    testing = false
                                }
                            },
                            shape = AppShapes.Full,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        ) {
                            if (testing) {
                                LoadingIndicator(modifier = Modifier.size(18.dp))
                            } else {
                                Icon(Icons.Rounded.NetworkCheck, null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("测试连接")
                        }

                        Button(
                            enabled = isValid,
                            onClick = {
                                onSave(buildConfig(), true)
                                onDismiss()
                            },
                            shape = AppShapes.Full,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        ) {
                            Text("保存并打开")
                        }
                    }

                    TextButton(
                        enabled = isValid,
                        onClick = {
                            onSave(buildConfig(), false)
                            onDismiss()
                        },
                    ) {
                        Text("仅保存配置")
                    }

                    if (initial != null && onDelete != null) {
                        Button(
                            onClick = {
                                onDelete(initial.id)
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppTheme.status.destructive,
                                contentColor = Color.White,
                            ),
                            shape = AppShapes.Full,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        ) {
                            Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("删除此连接")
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
            .height(44.dp)
            .clip(AppShapes.Full)
            .background(currentSurfaceColor(SurfaceLevel.INSET))
            .padding(4.dp),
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
                    animationSpec = tween(160),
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
                        style = AppText.SUBHEADLINE.style(
                            emphasized = isActive,
                            fontFamily = AppTheme.fontFamily,
                        ),
                        color = textColor,
                        maxLines = 1,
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
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val textStyle = AppText.BODY.style(fontFamily = AppTheme.fontFamily).copy(color = scheme.onSurface)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = spacing.listInsets.leading, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            modifier = Modifier.width(82.dp),
            maxLines = 1,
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
            Spacer(Modifier.width(4.dp))
            trailing()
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
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = spacing.listInsets.leading, vertical = 10.dp),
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
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
