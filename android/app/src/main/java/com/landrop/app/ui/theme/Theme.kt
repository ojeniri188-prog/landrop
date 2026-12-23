package com.landrop.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.landrop.app.core.ThemeMode

/**
 * Dark keeps the deep green-black background but flips the controls to warm
 * off-white. Light inverts the relationship: paper background, graphite
 * controls. The dashed staging frame follows primary in both themes.
 */
private val DarkColors = darkColorScheme(
    primary = Color(0xFFF3EEE2),
    onPrimary = Color(0xFF1A1A15),
    primaryContainer = Color(0xFF39352B),
    onPrimaryContainer = Color(0xFFF3EEE2),
    secondary = Color(0xFF35E0B0),
    onSecondary = Color(0xFF00251C),
    background = Color(0xFF06110F),
    onBackground = Color(0xFFE9F6F1),
    surface = Color(0xFF0C1C17),
    onSurface = Color(0xFFE9F6F1),
    surfaceVariant = Color(0xFF122620),
    onSurfaceVariant = Color(0xFF93ADA4),
    outline = Color(0xFF2F423B),
    outlineVariant = Color(0xFF1C2E28),
    error = Color(0xFFFF7A7A),
    onError = Color(0xFF2B0000),
    inverseSurface = Color(0xFFE9F6F1),
    inverseOnSurface = Color(0xFF11201B)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF262522),
    onPrimary = Color(0xFFFBF7EE),
    primaryContainer = Color(0xFFE8E2D5),
    onPrimaryContainer = Color(0xFF262522),
    secondary = Color(0xFF1E8E74),
    onSecondary = Color.White,
    background = Color(0xFFF8F5EE),
    onBackground = Color(0xFF1B1A16),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1A16),
    surfaceVariant = Color(0xFFEDE8DD),
    onSurfaceVariant = Color(0xFF6E6A60),
    outline = Color(0xFFD7D1C4),
    outlineVariant = Color(0xFFE8E3D8),
    error = Color(0xFFC13A32),
    onError = Color.White,
    inverseSurface = Color(0xFF2B2A26),
    inverseOnSurface = Color(0xFFF4F1E9)
)

private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        letterSpacing = 3.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 1.2.sp
    )
)

@Composable
fun LanDropTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val target = if (themeMode == ThemeMode.LIGHT) LightColors else DarkColors
    MaterialTheme(
        colorScheme = animateColors(target),
        typography = AppTypography,
        content = content
    )
}

/**
 * Smoothly interpolate every role the app paints with, so switching the theme
 * reads as one continuous color change instead of a hard swap.
 */
@Composable
private fun animateColors(target: ColorScheme): ColorScheme = target.copy(
    primary = animatedColor(target.primary, "primary"),
    onPrimary = animatedColor(target.onPrimary, "onPrimary"),
    primaryContainer = animatedColor(target.primaryContainer, "primaryContainer"),
    onPrimaryContainer = animatedColor(target.onPrimaryContainer, "onPrimaryContainer"),
    secondary = animatedColor(target.secondary, "secondary"),
    onSecondary = animatedColor(target.onSecondary, "onSecondary"),
    background = animatedColor(target.background, "background"),
    onBackground = animatedColor(target.onBackground, "onBackground"),
    surface = animatedColor(target.surface, "surface"),
    onSurface = animatedColor(target.onSurface, "onSurface"),
    surfaceVariant = animatedColor(target.surfaceVariant, "surfaceVariant"),
    onSurfaceVariant = animatedColor(target.onSurfaceVariant, "onSurfaceVariant"),
    outline = animatedColor(target.outline, "outline"),
    outlineVariant = animatedColor(target.outlineVariant, "outlineVariant"),
    error = animatedColor(target.error, "error"),
    onError = animatedColor(target.onError, "onError"),
    inverseSurface = animatedColor(target.inverseSurface, "inverseSurface"),
    inverseOnSurface = animatedColor(target.inverseOnSurface, "inverseOnSurface")
)

@Composable
private fun animatedColor(target: Color, label: String): Color =
    animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
        label = label
    ).value

/** Theme-aware backdrop: deep green-black in dark, warm paper in light. */
@Composable
fun Modifier.lanDropBackground(): Modifier {
    val colors = MaterialTheme.colorScheme
    // Both endpoints animate with the color scheme, so the gradient never jumps.
    val bottom = lerp(colors.background, colors.surface, 0.35f)
    val glow = colors.secondary.copy(alpha = 0.08f)
    return drawBehind {
        drawRect(Brush.verticalGradient(0f to colors.background, 1f to bottom))
        drawRect(
            Brush.radialGradient(
                colors = listOf(glow, glow.copy(alpha = 0f)),
                center = Offset(size.width * 0.5f, size.height * 0.08f),
                radius = size.width * 0.95f
            )
        )
    }
}