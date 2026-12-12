package com.onthedot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Leave this much below a screen's content, so it scrolls clear of the pill. */
val PILL_SPACE = 96.dp

/**
 * The layout of every screen: no header, and the screen's buttons in a floating pill at the bottom, shaped
 * like the app's icon: a blue line ending in the red dot. [pill] should end with a [PillDot]. It stays above
 * the keyboard.
 */
@Composable
fun PillScreen(
    pill: @Composable RowScope.() -> Unit,
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) = Scaffold(
    modifier = Modifier.imePadding(),
    snackbarHost = snackbarHost,
    floatingActionButtonPosition = FabPosition.Center,
    floatingActionButton = {
        Surface(shape = CircleShape, color = TubeBlue, contentColor = Color.White, shadowElevation = 6.dp) {
            Row(
                Modifier.padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = pill,
            )
        }
    },
    content = content,
)

/** The screen's main button. */
@Composable
fun PillDot(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) = FilledIconButton(
    onClick = onClick,
    enabled = enabled,
    modifier = Modifier.size(52.dp),
    colors = IconButtonDefaults.filledIconButtonColors(
        containerColor = TubeRed,
        contentColor = Color.White,
        disabledContainerColor = Color.White.copy(alpha = 0.15f),
        disabledContentColor = Color.White.copy(alpha = 0.4f),
    ),
) { Icon(icon, description) }
