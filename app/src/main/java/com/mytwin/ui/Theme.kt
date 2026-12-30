package com.mytwin.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Every colour is set: any left out falls back to Material's stock purple-grey.
private val Light = lightColorScheme(
    primary = Color(0xFF0F5F57), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBE4), onPrimaryContainer = Color(0xFF05302B), inversePrimary = Color(0xFF8FD8CC),
    secondary = Color(0xFF46625D), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7E8E4), onSecondaryContainer = Color(0xFF14302B),
    tertiary = Color(0xFF8A4F0F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE4C6), onTertiaryContainer = Color(0xFF4A2900),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFFBE1DE), onErrorContainer = Color(0xFF5F1412),
    background = Color(0xFFF2F7F5), onBackground = Color(0xFF13201D),
    surface = Color(0xFFF2F7F5), onSurface = Color(0xFF13201D),
    surfaceVariant = Color(0xFFDDE8E5), onSurfaceVariant = Color(0xFF4A5B57), surfaceTint = Color(0xFF0F5F57),
    inverseSurface = Color(0xFF26332F), inverseOnSurface = Color(0xFFEAF2EF),
    outline = Color(0xFF71827D), outlineVariant = Color(0xFFCFDBD8), scrim = Color.Black,
    surfaceBright = Color(0xFFFBFDFC), surfaceDim = Color(0xFFD5DEDB),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7FBF9), surfaceContainer = Color(0xFFE9F1EE),
    surfaceContainerHigh = Color(0xFFE3ECE9), surfaceContainerHighest = Color(0xFFDDE7E4),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8FD8CC), onPrimary = Color(0xFF00352F),
    primaryContainer = Color(0xFF17504A), onPrimaryContainer = Color(0xFFD0F2EB), inversePrimary = Color(0xFF0F5F57),
    secondary = Color(0xFFB2CBC5), onSecondary = Color(0xFF1D3530),
    secondaryContainer = Color(0xFF2B413C), onSecondaryContainer = Color(0xFFD7E8E4),
    tertiary = Color(0xFFF6BC7E), onTertiary = Color(0xFF4A2900),
    tertiaryContainer = Color(0xFF583A17), onTertiaryContainer = Color(0xFFFFE4C6),
    error = Color(0xFFF5B5AF), onError = Color(0xFF601410), errorContainer = Color(0xFF4F1E1B), onErrorContainer = Color(0xFFFBE1DE),
    background = Color(0xFF0D1413), onBackground = Color(0xFFE1EAE7),
    surface = Color(0xFF0D1413), onSurface = Color(0xFFE1EAE7),
    surfaceVariant = Color(0xFF33413E), onSurfaceVariant = Color(0xFFABBCB7), surfaceTint = Color(0xFF8FD8CC),
    inverseSurface = Color(0xFFE1EAE7), inverseOnSurface = Color(0xFF26332F),
    outline = Color(0xFF82938E), outlineVariant = Color(0xFF33413E), scrim = Color.Black,
    surfaceBright = Color(0xFF33403D), surfaceDim = Color(0xFF0D1413),
    surfaceContainerLowest = Color(0xFF080E0D), surfaceContainerLow = Color(0xFF131C1A), surfaceContainer = Color(0xFF182220),
    surfaceContainerHigh = Color(0xFF222E2B), surfaceContainerHighest = Color(0xFF2C3936),
)

/** Cards stand out from the background: white on light, raised on dark. */
val ColorScheme.card: Color get() = if (background.luminance() > 0.5f) surfaceContainerLowest else surfaceContainer

private val Type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.1.sp),
        bodySmall = bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.1.sp),
    )
}

private val Rounded = Shapes(
    extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MyTwinTheme(content: @Composable () -> Unit) =
    MaterialTheme(if (isSystemInDarkTheme()) Dark else Light, Rounded, Type, content)

/** Material icons that the small core set leaves out. The full set would add tens of megabytes. */
object TwinIcons {
    val Chats = icon(
        "Chats",
        "M21,6h-2v9H6v2c0,0.55 0.45,1 1,1h11l4,4V7c0,-0.55 -0.45,-1 -1,-1zM17,12V3c0,-0.55 -0.45,-1 -1,-1H3c-0.55,0 -1,0.45 -1,1v14l4,-4h10c0.55,0 1,-0.45 1,-1z",
    )
    val People = icon(
        "People",
        "M16,11c1.66,0 2.99,-1.34 2.99,-3S17.66,5 16,5c-1.66,0 -3,1.34 -3,3s1.34,3 3,3zM8,11c1.66,0 2.99,-1.34 2.99,-3S9.66,5 8,5C6.34,5 5,6.34 5,8s1.34,3 3,3z" +
            "M8,13c-2.33,0 -7,1.17 -7,3.5V19h14v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5zM16,13c-0.29,0 -0.62,0.02 -0.97,0.05 1.16,0.84 1.97,1.97 1.97,3.45V19h6v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5z",
    )
    val Spark = icon(
        "Spark",
        "M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zM11.5,9.5L9,4 6.5,9.5 1,12l5.5,2.5L9,20l2.5,-5.5L17,12l-5.5,-2.5z" +
            "M19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z",
    )
    val Clock = icon(
        "Clock",
        "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM16.2,16.2L11,13V7h1.5v5.2l4.5,2.7 -0.8,1.3z",
    )
    val Eye = icon(
        "Eye",
        "M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 -6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5z" +
            "M12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z",
    )
    val Battery = icon(
        "Battery",
        "M15.67,4H14V2h-4v2H8.33C7.6,4 7,4.6 7,5.33v15.33C7,21.4 7.6,22 8.33,22h7.33c0.74,0 1.34,-0.6 1.34,-1.33V5.33C17,4.6 16.4,4 15.67,4z",
    )
    val Undo = icon(
        "Undo",
        "M12.5,8c-2.65,0 -5.05,0.99 -6.9,2.6L2,7v9h9l-3.62,-3.62c1.39,-1.16 3.16,-1.88 5.12,-1.88 3.54,0 6.55,2.31 7.6,5.5l2.37,-0.78C21.08,11.03 17.15,8 12.5,8z",
    )

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()
}
