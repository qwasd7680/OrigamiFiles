package com.origami.files.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun SmbConnectionSheet(
    initial: SmbConnectionConfig?,
    onTest: suspend (SmbConnectionConfig) -> Result<Int>,
    onSave: (SmbConnectionConfig, Boolean) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: 445).toString()) }
    var shareName by remember { mutableStateOf(initial?.shareName ?: "") }
    var domain by remember { mutableStateOf(initial?.domain ?: "") }
    var anonymous by remember { mutableStateOf(initial?.anonymous ?: false) }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var passwordVisible by remember { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun buildConfig(): SmbConnectionConfig = SmbConnectionConfig(
        id = initial?.id ?: UUID.randomUUID().toString(),
        name = name.trim(),
        host = host.trim(),
        port = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: 445,
        shareName = shareName.trim().trim('/', '\\'),
        domain = domain.trim(),
        username = username.trim(),
        password = password,
        anonymous = anonymous,
    )

    val isValid = host.isNotBlank() && shareName.isNotBlank()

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
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (initial == null) "添加 SMB 连接" else "编辑 SMB 连接",
                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                    if (testStatus != null) {
                        StatusPill(
                            label = testStatus!!.second,
                            isWarning = !testStatus!!.first,
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("别名（可选）") },
                    placeholder = { Text("例如：家庭 NAS") },
                    singleLine = true,
                    shape = AppShapes.Md,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { input ->
                            val parsed = SmbPathUtils.parseEndpoint(input)
                            if (parsed != null) {
                                host = parsed.host
                                parsed.port?.let { port = it.toString() }
                                parsed.shareName?.let { shareName = it }
                            } else {
                                host = input
                            }
                        },
                        label = { Text("主机 / IP") },
                        placeholder = { Text("192.168.1.100 或 \\\\IP\\共享名") },
                        singleLine = true,
                        shape = AppShapes.Md,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5) },
                        label = { Text("端口") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = AppShapes.Md,
                        modifier = Modifier.weight(0.42f),
                    )
                }

                OutlinedTextField(
                    value = shareName,
                    onValueChange = { shareName = it },
                    label = { Text("共享名（Share）") },
                    placeholder = { Text("例如：Photos / qwasd") },
                    singleLine = true,
                    shape = AppShapes.Md,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = "匿名访问",
                            style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                        Text(
                            text = "开启后不使用账号密码连接",
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = anonymous, onCheckedChange = { anonymous = it })
                }

                if (!anonymous) {
                    OutlinedTextField(
                        value = domain,
                        onValueChange = { domain = it },
                        label = { Text("域（可选）") },
                        placeholder = { Text("WORKGROUP") },
                        singleLine = true,
                        shape = AppShapes.Md,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("用户名") },
                        singleLine = true,
                        shape = AppShapes.Md,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("密码") },
                        singleLine = true,
                        shape = AppShapes.Md,
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "切换密码可见性",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(Modifier.height(4.dp))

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
                                    .onFailure { err -> testStatus = false to (err.message?.take(22) ?: "连接失败") }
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
                        Spacer(Modifier.size(6.dp))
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
                    modifier = Modifier.align(Alignment.CenterHorizontally),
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
                        Spacer(Modifier.size(6.dp))
                        Text("删除此连接")
                    }
                }
            }
        }
    }
}
