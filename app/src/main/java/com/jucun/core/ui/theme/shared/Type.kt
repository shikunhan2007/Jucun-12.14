
package com.jucun.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// 默认字体配置
val Typography = Typography(
    headlineMedium = TextStyle(fontSize=23.sp,lineHeight=31.sp,fontWeight=FontWeight.Bold),
    headlineSmall = TextStyle(fontSize=20.sp,lineHeight=28.sp,fontWeight=FontWeight.Bold),
    titleLarge = TextStyle(fontSize=18.sp,lineHeight=25.sp,fontWeight=FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize=15.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize=14.sp,lineHeight=21.sp),
    bodySmall = TextStyle(fontSize=13.sp,lineHeight=19.sp),
    labelLarge = TextStyle(fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.Medium),
    labelSmall = TextStyle(fontSize=12.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium),
    labelMedium = TextStyle(fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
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
