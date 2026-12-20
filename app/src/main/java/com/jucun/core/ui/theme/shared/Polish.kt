package com.jucun.core.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class Accent(val ink: Color, val glow: Color) {
    Blue(Color(0xFF365EE4), Color(0xFF659CFF)),
    Gold(Color(0xFFE88A14), Color(0xFFFFBD48)),
    Mint(Color(0xFF008876), Color(0xFF33C9AC)),
    Violet(Color(0xFF7752D9), Color(0xFFAC8FFF)),
    Coral(Color(0xFFE14C58), Color(0xFFFF8B77)),
    Sky(Color(0xFF087CB4), Color(0xFF42C6ED))
}

@Composable
internal fun AccentIcon(icon: ImageVector,accent: Accent,edge: Dp=40.dp,solid:Boolean=false) {
    val dark=MaterialTheme.colorScheme.surface.luminance()<.4f
    val shape=RoundedCornerShape(edge*.32f)
    val brush=remember(accent,dark,solid) {
        if(solid) Brush.linearGradient(listOf(accent.glow,accent.ink))
        else Brush.linearGradient(listOf(accent.glow.copy(if(dark) .25f else .17f),accent.ink.copy(if(dark) .19f else .085f)))
    }
    Box(Modifier.size(edge).background(brush,shape),contentAlignment=Alignment.Center) {
        Icon(icon,null,Modifier.size(edge*.58f),tint=if(solid) Color.White else if(dark) accent.glow else accent.ink)
    }
}

@Composable
internal fun heroBrush(): Brush {
    val c=MaterialTheme.colorScheme
    val dark=c.background.luminance()<.4f
    return remember(c.primary,c.surface,dark) {
        Brush.linearGradient(listOf(
            lerp(c.surface,c.primary,if(dark) .08f else .045f),
            lerp(c.surface,c.primary,if(dark) .18f else .14f),
            lerp(c.surface,Accent.Mint.glow,if(dark) .11f else .12f)
        ))
    }
}
