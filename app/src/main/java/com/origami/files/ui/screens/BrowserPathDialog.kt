package com.origami.files.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import com.origami.files.R
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import kotlinx.coroutines.launch

@Composable
internal fun BrowserPathDialog(
    initialPath: String,
    scoped: Boolean,
    onJump: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialPath, TextRange(0, initialPath.length)))
    }
    var checking by remember { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val submit = {
        if (!checking && value.text.isNotBlank()) {
            val path = value.text
            checking = true
            failed = false
            scope.launch {
                try {
                    if (onJump(path)) onDismiss() else failed = true
                } finally {
                    checking = false
                }
            }
        }
    }
    fun handleEnter(event: KeyEvent): Boolean {
        if (event.key != Key.Enter && event.key != Key.NumPadEnter) return false
        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) submit()
        return true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Card,
        title = { Text(stringResource(R.string.browser_jump_title)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = {
                    if (value.text != it.text) failed = false
                    value = it
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    // Some IMEs convert keypad Enter to a newline before Compose gets the key.
                    // Leave regular Enter to the IME first so it can confirm a composing word.
                    .onPreInterceptKeyBeforeSoftKeyboard { it.key == Key.NumPadEnter && handleEnter(it) }
                    .onPreviewKeyEvent(::handleEnter),
                shape = AppShapes.Md,
                maxLines = 3,
                readOnly = checking,
                isError = failed,
                label = { Text(stringResource(R.string.browser_jump_path)) },
                supportingText = {
                    Text(
                        stringResource(
                            when {
                                failed -> R.string.browser_jump_error
                                scoped -> R.string.browser_jump_scoped
                                else -> R.string.browser_jump_hint
                            },
                        ),
                    )
                },
                trailingIcon = {
                    if (checking) {
                        LoadingIndicator(Modifier.size(AppSpace.space24))
                    } else if (value.text.isNotEmpty()) {
                        IconButton(onClick = {
                            value = TextFieldValue()
                            failed = false
                            focus.requestFocus()
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { submit() }),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            Button(onClick = submit, enabled = !checking && value.text.isNotBlank(), shape = AppShapes.Full) {
                Text(stringResource(R.string.browser_jump_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
