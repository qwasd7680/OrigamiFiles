package com.origami.files.ui.screens.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.origami.files.R
import java.util.Locale

@Composable
internal fun TranslationMenu(
    languages: List<String>,
    choice: String,
    colors: ImmersivePlayerColors,
    onSelect: (String) -> Unit,
) {
    var expanded by remember(languages) { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val current = if (choice == "off" || choice in languages) choice else "auto"
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(38.dp)) {
            Icon(
                Icons.Rounded.Translate,
                contentDescription = stringResource(R.string.audio_translation_language),
                tint = if (current == "off") colors.onSecondary else colors.accent,
                modifier = Modifier.size(21.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (tag in listOf("auto") + languages + "off") {
                val label = when (tag) {
                    "auto" -> stringResource(R.string.audio_translation_auto)
                    "off" -> stringResource(R.string.audio_translation_off)
                    "und" -> stringResource(R.string.audio_translation_unknown)
                    else -> Locale.forLanguageTag(tag).getDisplayName(locale).ifBlank { tag }
                }
                DropdownMenuItem(
                    text = { Text(label) },
                    trailingIcon = { if (tag == current) Icon(Icons.Rounded.Check, contentDescription = null) },
                    onClick = {
                        expanded = false
                        onSelect(tag)
                    },
                )
            }
        }
    }
}
