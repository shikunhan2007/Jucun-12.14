package com.jucun.core.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jucun.protocol.*

@Composable
internal fun BlockTitle(icon: ImageVector, accent: Accent, title: String, caption: String = "",
                        modifier: Modifier = Modifier, solid: Boolean = false) {
    val t = MaterialTheme.typography
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        AccentIcon(icon,accent,if(solid) 46.dp else 38.dp,solid)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,style=if(solid) t.titleLarge else t.titleMedium,fontWeight=FontWeight.Bold)
            if (caption.isNotBlank()) Text(caption,style=t.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun StatusPill(text: String, warning: Boolean=false) {
    val c=MaterialTheme.colorScheme
    val ink=if (warning) c.error else c.primary
    Text(text,Modifier.background(ink.copy(alpha=.10f),CircleShape).padding(horizontal=11.dp,vertical=5.dp),
        color=ink,style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.SemiBold)
}

@Composable
internal fun TransferSteps(state: ModelState) {
    val c=MaterialTheme.colorScheme
    val phase=state.step
    val stage=when(phase) {
        Phase.VERIFY,Phase.QUEUED -> 1
        Phase.SEND,Phase.RETRY -> 2
        Phase.DONE -> 3
        else -> 0
    }
    val steps=listOf("下载" to Icons.Rounded.CloudDownload,"校验" to Icons.Rounded.VerifiedUser,
        "传输" to Icons.AutoMirrored.Rounded.Send,"就绪" to Icons.Rounded.Check)
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            steps.forEachIndexed { index, (title,icon) ->
                if(index>0) HorizontalDivider(Modifier.weight(1f).padding(bottom=23.dp),
                    color=if(index<=stage) c.primary else c.outlineVariant,thickness=2.dp)
                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    if (index<=stage) AccentIcon(if(index<stage) Icons.Rounded.Check else icon,
                        if (index<stage || stage==3) Accent.Mint else Accent.Blue,34.dp,true)
                    else Box(Modifier.size(34.dp).background(c.surfaceVariant,CircleShape),contentAlignment=Alignment.Center) {
                        Icon(icon,null,Modifier.size(19.dp),tint=c.onSurfaceVariant)
                    }
                    Text(title,style=MaterialTheme.typography.labelMedium,
                        color=if(index<=stage) c.onSurface else c.onSurfaceVariant)
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(state.text,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,
                color=if(phase==Phase.RETRY || phase==Phase.FAILED) c.error else c.onSurface)
            if(phase.active && phase!=Phase.QUEUED && phase!=Phase.WAIT) StatusPill("${state.percent}%")
        }
        if(phase==Phase.WAIT || phase==Phase.QUEUED) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if(phase.active) LinearProgressIndicator(progress={state.progress},modifier=Modifier.fillMaxWidth())
    }
}
