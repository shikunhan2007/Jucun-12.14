package com.jucun.core.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jucun.core.classification.ScanMode
import com.jucun.core.ui.theme.*

@Composable
internal fun ScanJourney(current:Int,canReview:Boolean,enabled:Boolean,open:(Int)->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(bottom=10.dp),verticalAlignment=Alignment.CenterVertically) {
        listOf("选择文件","分类结果").forEachIndexed { i,title ->
            val selected=current.coerceAtMost(1)==i
            val past=current.coerceAtMost(1)>i
            if(i>0) Icon(Icons.Rounded.ChevronRight,null,Modifier.size(16.dp),tint=c.outline)
            Surface(selected=selected,onClick={open(i)},modifier=Modifier.weight(1f),
                enabled=enabled && (i==0 || (i==1 && canReview)),
                color=if(selected) c.primaryContainer else Color.Transparent,shape=MaterialTheme.shapes.medium) {
                Row(Modifier.heightIn(min=48.dp).padding(horizontal=3.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.Center) {
                    Box(Modifier.sizeIn(minWidth=25.dp,minHeight=25.dp).background(when { selected->c.primary; past->Accent.Mint.ink; else->c.surfaceVariant },CircleShape),
                        contentAlignment=Alignment.Center) {
                        if(past) Icon(Icons.Rounded.Check,null,Modifier.size(14.dp),tint=Color.White)
                        else Text((i+1).toString(),style=MaterialTheme.typography.labelSmall,color=if(selected)c.onPrimary else c.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(title,style=MaterialTheme.typography.labelLarge,fontWeight=if(selected) FontWeight.Bold else FontWeight.Medium,
                        color=if(selected)c.onPrimaryContainer else c.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun ModeChoices(mode:ScanMode,enabled:Boolean,supported:Boolean,gallery:Boolean,choose:(ScanMode)->Unit) {
    val c=MaterialTheme.colorScheme
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("扫描方式",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        ScanMode.values().filterNot { gallery && it == ScanMode.FAST }.forEach { option ->
            val (icon,accent)=when(option) {
                ScanMode.FAST -> Icons.Rounded.Bolt to Accent.Gold
                ScanMode.SMART -> Icons.Rounded.AutoAwesome to Accent.Blue
                ScanMode.DEEP -> Icons.Rounded.Psychology to Accent.Violet
            }
            val active=option==mode
            val available=option!=ScanMode.DEEP || supported
            Surface(selected=active,onClick={choose(option)},modifier=Modifier.weight(1f),
                enabled=enabled && available,shape=MaterialTheme.shapes.medium,
                color=if(active) c.primaryContainer else c.surface,
                border=androidx.compose.foundation.BorderStroke(1.dp,if(active)c.primary else c.outlineVariant)) {
                Column(Modifier.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    AccentIcon(icon,accent,34.dp,active)
                    Spacer(Modifier.height(5.dp))
                    Text(option.title,style=MaterialTheme.typography.titleSmall,
                        color=if(!available)c.outline else if(active)c.onPrimaryContainer else c.onSurface)
                }
            }
        }
        }
        Text(when(mode) {
            ScanMode.FAST -> "只看文件名，适合快速整理文档"
            ScanMode.SMART -> if (gallery) "识别图片里的文字，按内容分类" else "推荐 · 识别文件名、正文和图片里的文字"
            ScanMode.DEEP -> if (gallery) "用千问分析图片里的文字" else "用千问细读复杂文档，耗时较长"
        },style=MaterialTheme.typography.bodyMedium,color=c.onSurfaceVariant)
    }
}

@Composable
internal fun StepAction(text:String,note:String,enabled:Boolean,action:()->Unit) {
    val c=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top=6.dp,bottom=10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(note.isNotBlank()) Text(note,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
        Button(onClick=action,enabled=enabled,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp),
            shape=MaterialTheme.shapes.large) {
            Text(text,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(6.dp))
            Icon(if(text.startsWith("确认移动")) Icons.Rounded.Check else Icons.Rounded.ChevronRight,null,Modifier.size(22.dp))
        }
    }
}
