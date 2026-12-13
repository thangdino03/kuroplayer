package app.kuroaudio.player.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroTheme

@Composable
fun KuroApp() {
    val engineStatus = remember { KuroEngine.getStatus() }

    KuroTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = KuroColors.Background,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(KuroColors.Background)
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "KUROAUDIO",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "BIT-PERFECT PLAYER",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)

                // Center Content
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = KuroColors.Surface,
                        border = BorderStroke(1.dp, KuroColors.Border),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(KuroColors.Accent, CircleShape),
                                )
                                Text(
                                    text = "RUST AUDIO CORE",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }

                            Text(
                                text = engineStatus,
                                color = KuroColors.TextPrimary,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.SansSerif,
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(KuroColors.SurfaceElevated, RoundedCornerShape(6.dp))
                                    .border(1.dp, KuroColors.Border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "BRIDGE",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "UniFFI -> Kotlin Compose Multiplatform",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = KuroColors.Border)

                // Bottom Status Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(KuroColors.Background)
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "app.kuroaudio.player",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        text = "FLAT DARK MINIMALIST",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}
