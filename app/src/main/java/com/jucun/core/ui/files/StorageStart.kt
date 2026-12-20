package com.jucun.core.ui.files

import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jucun.core.model.FileInfo
import com.jucun.core.scanner.*
import com.jucun.core.ui.theme.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Place(val name:String,val path:String,val icon:ImageVector,val accent:Accent)

@Composable
internal fun StorageStart(roots:List<FileInfo>, phone:Boolean, ready:Boolean, message:String,
                          filters:()->Unit, open:(String)->Unit,details:(FileInfo)->Unit,
                          access:()->Unit,typeFilter:(String)->Unit,switchTab:(String)->Unit,folders:List<CatalogFolder>,manage:()->Unit) {
    val c=MaterialTheme.colorScheme
    val t=MaterialTheme.typography
    val primary=remember(roots,phone) {
        if(phone) roots.firstOrNull { filePath(Uri.parse(it.uri))==Environment.getExternalStorageDirectory() } else null
    }
    val places by produceState<List<Place>>(emptyList(),primary) {
        val source=primary ?: run { value=emptyList();return@produceState }
        value=withContext(Dispatchers.IO) {
            val dir=filePath(Uri.parse(source.uri))
            listOf(
                Place("下载",Environment.DIRECTORY_DOWNLOADS,Icons.Rounded.FileDownload,Accent.Blue),
                Place("文档",Environment.DIRECTORY_DOCUMENTS,Icons.Rounded.Description,Accent.Violet),
                Place("相机",Environment.DIRECTORY_DCIM,Icons.Rounded.PhotoCamera,Accent.Mint),
                Place("图片库",Environment.DIRECTORY_PICTURES,Icons.Rounded.Collections,Accent.Coral)
            ).mapNotNull { p ->
                val folder=File(dir,p.path)
                runCatching {
                    if(folder.isDirectory && folder.canRead() && folder.canonicalFile==folder.absoluteFile && accessible(dir,folder))
                        p.copy(path=Uri.fromFile(folder).toString()) else null
                }.getOrNull()
            }
        }
    }
    @Composable fun RowScope.Quick(name:String,icon:ImageVector,accent:Accent,action:()->Unit) {
        Surface(onClick=action,modifier=Modifier.weight(1f),shape=MaterialTheme.shapes.large,color=c.surface) {
            Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                AccentIcon(icon,accent,34.dp)
                Text(name,Modifier.padding(start=9.dp).weight(1f),style=t.labelLarge)
            }
        }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(ready && roots.isEmpty()) {
            Surface(onClick=access,shape=MaterialTheme.shapes.extraLarge) {
                Column(Modifier.fillMaxWidth().background(heroBrush()).padding(20.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    BlockTitle(Icons.Rounded.FolderOpen,Accent.Blue,"浏览手机文件",
                        if(phone) "暂时没有可读取的存储位置，请检查访问设置。" else "开启手机存储访问，或只添加你想查看的文件夹。",solid=true)
                    StatusPill(if(phone) "检查访问设置" else "设置文件访问")
                }
            }
        }
        if(message.isNotBlank()) Text(message,style=t.bodySmall,color=c.onSurfaceVariant)
        roots.sortedByDescending { it==primary }.forEach { root ->
            val main = root==primary
            Surface(onClick={open(root.uri)},shape=MaterialTheme.shapes.extraLarge,color=c.surface) {
                Column(Modifier.fillMaxWidth().background(heroBrush()).padding(18.dp),
                    verticalArrangement=Arrangement.spacedBy(13.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        BlockTitle(if(main) Icons.Rounded.PhoneAndroid else Icons.Rounded.FolderOpen,
                            if(main) Accent.Blue else Accent.Gold,if(main) "手机存储" else root.name,
                            if(main) "按文件夹浏览和管理手机里的文件" else "查看这个位置的文件和子文件夹",
                            Modifier.weight(1f),true)
                        IconButton(onClick={details(root)}) { Icon(Icons.Rounded.MoreVert,"查看存储位置详情") }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(if(main) "浏览手机文件" else "打开文件夹",style=t.labelLarge,
                            fontWeight=FontWeight.Bold,color=c.primary)
                        Icon(Icons.Rounded.ChevronRight,null,tint=c.primary)
                        Spacer(Modifier.weight(1f))
                        Text(if(main) "内部共享存储" else "可访问",style=t.bodySmall,color=c.onSurfaceVariant)
                    }
                }
            }
        }
        CatalogButton(folders,manage)
        if(places.isNotEmpty() && primary!=null) {
            Text("常用文件夹",style=t.titleMedium,fontWeight=FontWeight.Bold)
            places.chunked(2).forEach { pair ->
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    pair.forEach { place -> Quick(place.name,place.icon,place.accent) { open(place.path) } }
                    if(pair.size==1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if(roots.isNotEmpty()) {
            Surface(shape=MaterialTheme.shapes.extraLarge,color=c.surface) {
                Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("按类型查看",Modifier.weight(1f).padding(start=4.dp),style=t.titleMedium,fontWeight=FontWeight.Bold)
                        TextButton(onClick=filters) { Icon(Icons.Rounded.Tune,null,Modifier.size(17.dp));Text(" 更多筛选") }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        listOf(Triple("文档",Icons.Rounded.Description,Accent.Blue),
                            Triple("图片",Icons.Rounded.Image,Accent.Mint),Triple("视频",Icons.Rounded.Movie,Accent.Violet),
                            Triple("音频",Icons.Rounded.MusicNote,Accent.Coral)).forEach { (name,icon,tint) ->
                            Surface(onClick={typeFilter(name)},modifier=Modifier.weight(1f),shape=MaterialTheme.shapes.medium,color=c.surface) {
                                Column(Modifier.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                    AccentIcon(icon,tint,38.dp,true)
                                    Text(name,Modifier.padding(top=6.dp),style=t.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Quick("最近打开",Icons.Rounded.Schedule,Accent.Sky) { switchTab("最近") }
            Quick("我的收藏",Icons.Rounded.Star,Accent.Gold) { switchTab("收藏") }
        }
        Text("打开文件夹后，长按文件可多选、收藏或批量分类。",style=t.bodySmall,color=c.onSurfaceVariant)
    }
}
