package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace

@Composable
internal fun AudioPlayerSheet(
    colors: ImmersivePlayerColors,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The sheet surface also covers the system navigation inset below its content.
    OrigamiBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.bgMid,
        contentColor = colors.onPrimary,
        dragHandle = null,
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(vertical = AppSpace.space12)
                .size(AppSpace.space36, AppSpace.space4)
                .background(colors.onSecondary.copy(alpha = 0.45f), AppShapes.Full),
        )
        content()
    }
}
