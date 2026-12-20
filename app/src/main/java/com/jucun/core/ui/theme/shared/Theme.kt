
package com.jucun.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

@Composable
fun JucunTheme(
    theme: String = "SYSTEM",
    color: String = "BLUE",
    fontSize: String = "MEDIUM",
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // 主题模式
    val useDarkTheme = when (theme.uppercase()) {
        "LIGHT" -> false
        "DARK" -> true
        else -> darkTheme
    }

    val colorScheme=remember(useDarkTheme,color) {
        // 主色板
        val palette = when (color.uppercase()) {
            "GREEN" -> ThemePalette(
                primary = Color(0xFF147151),
                secondary = Color(0xFF38725C),
                tertiary = Color(0xFF597127),
                primaryContainer = Color(0xFFD5EBDD),
                secondaryContainer = Color(0xFFE0EFE5),
                tertiaryContainer = Color(0xFFEAF0D7),
                lightBackground = Color(0xFFF5FAF6),
                lightSurface = Color(0xFFFFFFFF),
                lightContainer = Color(0xFFECF5EF)
            )

            "PURPLE" -> ThemePalette(
                primary = Color(0xFF7045BB),
                secondary = Color(0xFF745B9F),
                tertiary = Color(0xFF8B5181),
                primaryContainer = Color(0xFFE8DFF8),
                secondaryContainer = Color(0xFFF0EAF7),
                tertiaryContainer = Color(0xFFF5E8F4),
                lightBackground = Color(0xFFFAF7FC),
                lightSurface = Color(0xFFFFFFFF),
                lightContainer = Color(0xFFF2EDF7)
            )

            "ORANGE" -> ThemePalette(
                primary = Color(0xFFB54B0A),
                secondary = Color(0xFF95572B),
                tertiary = Color(0xFF8A5B0F),
                primaryContainer = Color(0xFFFFE4CC),
                secondaryContainer = Color(0xFFFFEEDF),
                tertiaryContainer = Color(0xFFFFF3D6),
                lightBackground = Color(0xFFFFF8F2),
                lightSurface = Color(0xFFFFFFFF),
                lightContainer = Color(0xFFFFF0E3)
            )

            else -> ThemePalette(
                primary = Color(0xFF3755CC),
                secondary = Color(0xFF435C82),
                tertiary = Color(0xFF08776E),
                primaryContainer = Color(0xFFE3EAFF),
                secondaryContainer = Color(0xFFE9EFFA),
                tertiaryContainer = Color(0xFFD6F5ED),
                lightBackground = Color(0xFFF5F7FB),
                lightSurface = Color(0xFFFFFFFF),
                lightContainer = Color(0xFFEDF0F7)
            )
        }

        // 完整浅色方案
        val lightScheme = lightColorScheme(
            primary = palette.primary,
            onPrimary = Color.White,

            primaryContainer = palette.primaryContainer,
            onPrimaryContainer = Color(0xFF24202B),

            secondary = palette.secondary,
            onSecondary = Color.White,
            secondaryContainer = palette.secondaryContainer,
            onSecondaryContainer = Color(0xFF29252D),

            tertiary = palette.tertiary,
            onTertiary = Color.White,
            tertiaryContainer = palette.tertiaryContainer,
            onTertiaryContainer = Color(0xFF292929),

            background = palette.lightBackground,
            onBackground = Color(0xFF192338),

            surface = palette.lightSurface,
            onSurface = Color(0xFF192338),

            surfaceVariant = palette.lightContainer,
            onSurfaceVariant = Color(0xFF59677D),

            surfaceContainerLowest = Color.White,
            surfaceContainerLow = palette.lightBackground,
            surfaceContainer = palette.lightContainer,
            surfaceContainerHigh = palette.primaryContainer,
            surfaceContainerHighest = palette.secondaryContainer,

            outline = Color(0xFF738096),
            outlineVariant = Color(0xFFDFE5EF),

            error = Color(0xFFBA1A1A),
            onError = Color.White
        )

        // 完整深色方案
        val darkScheme = darkColorScheme(
            primary = when (color.uppercase()) {
                "GREEN" -> Color(0xFF8BD3A8)
                "PURPLE" -> Color(0xFFC5B3F0)
                "ORANGE" -> Color(0xFFFFB979)
                else -> Color(0xFF9CCAFF)
            },
            onPrimary = Color(0xFF202020),

            primaryContainer = when (color.uppercase()) {
                "GREEN" -> Color(0xFF245C3D)
                "PURPLE" -> Color(0xFF493878)
                "ORANGE" -> Color(0xFF804313)
                else -> Color(0xFF174B80)
            },
            onPrimaryContainer = Color(0xFFF8F5FF),

            secondary = when (color.uppercase()) {
                "GREEN" -> Color(0xFFA6D5B8)
                "PURPLE" -> Color(0xFFD0C2ED)
                "ORANGE" -> Color(0xFFFFD0A7)
                else -> Color(0xFFB5D4F5)
            },
            onSecondary = Color(0xFF202020),

            secondaryContainer = Color(0xFF263447),
            onSecondaryContainer = Color(0xFFF1EDF5),

            tertiary = when (color.uppercase()) {
                "GREEN" -> Color(0xFFD1DF9A)
                "PURPLE" -> Color(0xFFE4C1E8)
                "ORANGE" -> Color(0xFFFFD982)
                else -> Color(0xFF9EDCE5)
            },
            onTertiary = Color(0xFF202020),

            tertiaryContainer = Color(0xFF3C3940),
            onTertiaryContainer = Color(0xFFF5EFF7),

            background = Color(0xFF10141E),
            onBackground = Color(0xFFF1F0F4),

            surface = Color(0xFF192338),
            onSurface = Color(0xFFF1F0F4),

            surfaceVariant = Color(0xFF2A3648),
            onSurfaceVariant = Color(0xFFB7C3D9),

            surfaceContainerLowest = Color(0xFF101014),
            surfaceContainerLow = Color(0xFF192338),
            surfaceContainer = Color(0xFF232E43),
            surfaceContainerHigh = Color(0xFF29364D),
            surfaceContainerHighest = Color(0xFF32405A),

            outline = Color(0xFF938E99),
            outlineVariant = Color(0xFF344155),

            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005)
        )

        if (useDarkTheme) {
            darkScheme
        } else {
            lightScheme
        }

    }
    val typography = remember(fontSize) { createAppTypography(fontSize) }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        shapes = remember { Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(18.dp),
            extraLarge = RoundedCornerShape(22.dp)
        ) },
        content = content
    )
}

private data class ThemePalette(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val primaryContainer: Color,
    val secondaryContainer: Color,
    val tertiaryContainer: Color,
    val lightBackground: Color,
    val lightSurface: Color,
    val lightContainer: Color
)
