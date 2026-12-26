package app.kuroaudio.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroIcons
import app.kuroaudio.player.ui.theme.KuroSans

/**
 * Custom undecorated title bar, Windows only. The empty middle strip is the window drag
 * region (double-click toggles maximize); the right side has Minimize / Fullscreen / Close.
 */
@Composable
fun WindowTitleBar(
    isFullscreen: Boolean,
    accentColor: Color,
    onMinimize: () -> Unit,
    onToggleMaximize: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onClose: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(KuroColors.Background.copy(alpha = 0.86f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Brush.linearGradient(listOf(accentColor, accentColor.copy(alpha = 0.55f)))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "K",
                    color = KuroColors.Background,
                    fontSize = 10.sp,
                    fontFamily = KuroSans,
                    fontWeight = FontWeight.Black,
                )
            }
            Text(
                text = "KuroAudio",
                color = KuroColors.TextSecondary,
                fontSize = 11.sp,
                fontFamily = KuroSans,
                fontWeight = FontWeight.Medium,
            )
        }

        // Drag region + double-click maximize.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { onToggleMaximize() })
                },
        )

        WindowControlButton(
            icon = KuroIcons.Minimize,
            description = "Thu nhỏ",
            accent = accentColor,
            onClick = onMinimize,
        )
        WindowControlButton(
            icon = if (isFullscreen) KuroIcons.FullscreenExit else KuroIcons.Maximize,
            description = if (isFullscreen) "Thoát toàn màn hình" else "Toàn màn hình",
            accent = accentColor,
            onClick = onToggleFullscreen,
        )
        Spacer(modifier = Modifier.width(2.dp))
        WindowControlButton(
            icon = KuroIcons.Close,
            description = "Thoát",
            accent = accentColor,
            onClick = onClose,
            isClose = true,
        )
        Spacer(modifier = Modifier.width(6.dp))
    }
}

@Composable
private fun WindowControlButton(
    icon: ImageVector,
    description: String,
    accent: Color,
    onClick: () -> Unit,
    isClose: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(
        modifier = Modifier
            .width(42.dp)
            .fillMaxHeight()
            .background(
                when {
                    hovered && isClose -> KuroColors.Danger
                    hovered -> KuroColors.Hover
                    else -> Color.Transparent
                },
            )
            .hoverable(source)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (hovered && isClose) Color.White else KuroColors.TextSecondary,
            modifier = Modifier.size(15.dp),
        )
    }
}
