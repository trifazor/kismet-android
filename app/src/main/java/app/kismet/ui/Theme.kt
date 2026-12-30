package app.kismet.ui
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** Everything short is handwritten; longer text stays in the phone's own font. */
private val HandType = Typography().run {
    fun TextStyle.hand(size: Int) = copy(fontFamily = Hand, fontSize = size.sp, lineHeight = (size * 1.08f).sp, letterSpacing = 0.sp)
    copy(
        displayLarge = displayLarge.hand(60), displayMedium = displayMedium.hand(48), displaySmall = displaySmall.hand(42),
        displayLargeEmphasized = displayLargeEmphasized.hand(60), displayMediumEmphasized = displayMediumEmphasized.hand(48), displaySmallEmphasized = displaySmallEmphasized.hand(42),
        headlineLarge = headlineLarge.hand(40), headlineMedium = headlineMedium.hand(37), headlineSmall = headlineSmall.hand(33),
        headlineLargeEmphasized = headlineLargeEmphasized.hand(40), headlineMediumEmphasized = headlineMediumEmphasized.hand(37), headlineSmallEmphasized = headlineSmallEmphasized.hand(33),
        titleLarge = titleLarge.hand(29), titleMedium = titleMedium.hand(25), titleLargeEmphasized = titleLargeEmphasized.hand(29), titleMediumEmphasized = titleMediumEmphasized.hand(25),
        labelLarge = labelLarge.hand(21), labelLargeEmphasized = labelLargeEmphasized.hand(21),
    )
}

@Composable
fun KismetTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ink = if (dark) Color(0xFFF7F5EF) else Color(0xFF161612)
    val paper = if (dark) Color(0xFF1A1917) else Color(0xFFF7F5EF)
    val accent = if (dark) Color(0xFFFF987F) else Color(0xFFB33520)
    MaterialExpressiveTheme(
        colorScheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
            surface = paper, background = paper, onSurface = ink, onBackground = ink, primary = accent,
            primaryContainer = if (dark) Color(0xFF59281D) else Color(0xFFFFDFCC), onPrimaryContainer = ink,
            secondaryContainer = if (dark) Color(0xFF393731) else Color(0xFFEAE7DD), onSecondaryContainer = ink,
            surfaceContainerLowest = paper, surfaceContainerLow = paper,
            surfaceContainer = androidx.compose.ui.graphics.lerp(paper, ink, .04f),
            surfaceContainerHigh = androidx.compose.ui.graphics.lerp(paper, ink, .07f),
            surfaceContainerHighest = androidx.compose.ui.graphics.lerp(paper, ink, .11f),
            secondary = ink, onSecondary = paper, onPrimary = paper,
            tertiaryContainer = androidx.compose.ui.graphics.lerp(paper, accent, .14f), onTertiaryContainer = ink,
        ),
        typography = HandType,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
