package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val TalkBackDarkColorScheme = darkColorScheme(
  primary = ElectricCyan,
  onPrimary = OnCyanDark,
  primaryContainer = CyanContainerDark,
  onPrimaryContainer = OnCyanContainerDark,
  secondary = WarmAmber,
  onSecondary = OnAmberDark,
  secondaryContainer = AmberContainerDark,
  onSecondaryContainer = OnAmberContainerDark,
  tertiary = EmeraldMint,
  onTertiary = OnEmeraldDark,
  tertiaryContainer = EmeraldContainerDark,
  onTertiaryContainer = OnEmeraldContainerDark,
  error = CoralRose,
  onError = OnRoseDark,
  errorContainer = RoseContainerDark,
  onErrorContainer = OnRoseContainerDark,
  background = SlateVoid,
  onBackground = TextPrimaryDark,
  surface = SlateSurface,
  onSurface = TextPrimaryDark,
  surfaceVariant = SlateElevated,
  onSurfaceVariant = TextSecondaryDark,
  outline = SlateOutline,
)

private val TalkBackLightColorScheme = lightColorScheme(
  primary = DeepCyan,
  onPrimary = Color.White,
  primaryContainer = CyanContainerLight,
  onPrimaryContainer = OnCyanContainerLight,
  secondary = DeepAmber,
  onSecondary = Color.White,
  secondaryContainer = AmberContainerLight,
  onSecondaryContainer = OnAmberContainerLight,
  tertiary = DeepEmerald,
  onTertiary = Color.White,
  tertiaryContainer = EmeraldContainerLight,
  onTertiaryContainer = OnEmeraldContainerLight,
  error = DeepRose,
  onError = Color.White,
  errorContainer = RoseContainerLight,
  onErrorContainer = OnRoseContainerLight,
  background = DaylightBg,
  onBackground = TextPrimaryLight,
  surface = DaylightSurface,
  onSurface = TextPrimaryLight,
  surfaceVariant = DaylightElevated,
  onSurfaceVariant = TextSecondaryLight,
  outline = DaylightOutline,
)

val TalkBackShapes = Shapes(
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(22.dp),
)

@Composable
fun TalkBackAiTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) TalkBackDarkColorScheme else TalkBackLightColorScheme
  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = TalkBackShapes,
    content = content,
  )
}
