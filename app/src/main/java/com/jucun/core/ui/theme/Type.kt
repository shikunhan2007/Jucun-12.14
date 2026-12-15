
package com.jucun.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// 默认字体配置
val Typography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    )
)

// 根据用户设置生成全局字体
fun createAppTypography(fontSizeOption: String): Typography {

    val scale = when (fontSizeOption.uppercase()) {
        "SMALL" -> 0.9f
        "LARGE" -> 1.15f
        else -> 1.0f
    }

    fun TextStyle.scaled(): TextStyle {
        return copy(
            fontSize = this.fontSize * scale,

            lineHeight = if (this.lineHeight.isSp) {
                this.lineHeight * scale
            } else {
                this.lineHeight
            },

            letterSpacing = if (this.letterSpacing.isSp) {
                this.letterSpacing * scale
            } else {
                this.letterSpacing
            }
        )
    }

    val base = Typography

    return base.copy(
        displayLarge = base.displayLarge.scaled(),
        displayMedium = base.displayMedium.scaled(),
        displaySmall = base.displaySmall.scaled(),

        headlineLarge = base.headlineLarge.scaled(),
        headlineMedium = base.headlineMedium.scaled(),
        headlineSmall = base.headlineSmall.scaled(),

        titleLarge = base.titleLarge.scaled(),
        titleMedium = base.titleMedium.scaled(),
        titleSmall = base.titleSmall.scaled(),

        bodyLarge = base.bodyLarge.scaled(),
        bodyMedium = base.bodyMedium.scaled(),
        bodySmall = base.bodySmall.scaled(),

        labelLarge = base.labelLarge.scaled(),
        labelMedium = base.labelMedium.scaled(),
        labelSmall = base.labelSmall.scaled()
    )
}
