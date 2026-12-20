package com.jucun.core.ui.files

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jucun.core.scanner.*
import com.jucun.core.ui.theme.*
import kotlinx.coroutines.*

internal fun folderTitle(key:String)=readablePlace(displayPath(Uri.parse(key)))

@Composable
internal fun CatalogButton(folders:List<CatalogFolder>,onClick:()->Unit) {
    val count=folders.count { it.original==null }
    Surface(onClick=onClick,shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
            BlockTitle(Icons.Rounded.FolderSpecial,Accent.Gold,"整理文件夹 · $count",
                when { folders.isEmpty()->"整理后，在这里查看和管理文件夹";count==0->"查看回收站中的文件夹";else->"打开、移动、重命名或移入回收站" },Modifier.weight(1f))
            Icon(Icons.Rounded.ChevronRight,null)
        }
    }
}

@Composable
internal fun CatalogList(folders:List<CatalogFolder>,close:()->Unit,open:(String)->Unit,manage:(CatalogFolder)->Unit) {
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxWidth(.94f).fillMaxHeight(.82f),shape=MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("整理文件夹",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    IconButton(onClick=close) { Icon(Icons.Rounded.Close,"关闭") }
                }
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(folders.isEmpty()) item {
                        BlockTitle(Icons.Rounded.FolderOpen,Accent.Gold,"还没有整理过文件",
                            "扫描后点「确认移动」，默认在手机存储或已授权目录的「矩存整理」下按分类建文件夹。")
                    }
                    items(folders,key={it.uri}) { folder ->
                        val deleted=folder.original!=null
                        val path=folderTitle(folder.original ?: folder.uri)
                        Surface(color=MaterialTheme.colorScheme.surfaceContainerLow,shape=MaterialTheme.shapes.large) {
                            Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                BlockTitle(if(deleted) Icons.Rounded.RestoreFromTrash else Icons.Rounded.Folder,
                                    if(deleted) Accent.Coral else Accent.Gold,path.substringAfterLast('/').trim(),
                                    when { deleted->"在回收站";folder.created->"矩存新建";else->"沿用已有位置" })
                                Text(path,style=MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    if(!deleted) FilledTonalButton(onClick={open(folder.uri)},modifier=Modifier.weight(1f)) { Text("打开") }
                                    if(folder.created) OutlinedButton(onClick={manage(folder)},modifier=Modifier.weight(1f)) {
                                        Text(if(deleted)"恢复" else "管理")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FolderManager(folder:CatalogFolder,close:()->Unit,done:(FolderChange)->Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val catalog=remember { FolderCatalog(ctx) }
    val key=folder.uri
    val path=displayPath(Uri.parse(folder.original ?: key))
    var value by remember(folder) { mutableStateOf(path.substringAfterLast('/')) }
    var naming by remember(folder) { mutableStateOf(false) }
    var checking by remember(folder) { mutableStateOf(false) }
    var change by remember(folder) { mutableStateOf<FolderChange?>(null) }
    var error by remember(folder) { mutableStateOf("") }
    val phone=rememberPhoneAccess()
    val c=MaterialTheme.colorScheme
    val t=MaterialTheme.typography
    fun work(block:suspend ()->Unit) {
        if(checking) return
        error=""
        checking=true
        scope.launch {
            try { block() }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { error=friendly(e);change=null }
            finally { checking=false }
        }
    }
    fun prepare(action:FolderAction,input:String="")=work { change=catalog.plan(key,action,input) }
    val task=change
    val deleted=folder.original!=null
    AlertDialog(onDismissRequest={if(!checking) close()},title={
        Text(when {task!=null->"确认${task.action.title}？"; naming->"重命名文件夹";deleted->"恢复文件夹";else->"管理文件夹"})
    },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            BlockTitle(Icons.Rounded.Folder,Accent.Gold,path.substringAfterLast('/'),if(deleted)"删除前的位置" else "当前位置")
            Text(path,style=t.bodyMedium)
            when {
                checking -> { LinearProgressIndicator(Modifier.fillMaxWidth());Text("正在核对文件夹…") }
                task!=null -> {
                    val s=task.snapshot
                    Text("共 ${s.files} 份文件、${s.folders} 个子文件夹\n"+Formatter.formatFileSize(ctx,s.bytes))
                    Text(when(task.action) {
                        FolderAction.TRASH -> "整个文件夹及内容将移入回收站，可在「空间清理」中恢复。"
                        FolderAction.RESTORE -> "恢复到原位置，不覆盖同名文件夹。"
                        else -> "新位置\n"+task.to.path
                    },style=t.bodyLarge,color=if(task.action==FolderAction.TRASH)c.error else c.primary)
                }
                !key.startsWith("file:") -> {
                    Text("这个位置由系统文件服务提供，需在系统文件管理器中操作。")
                    OutlinedButton(onClick={
                        try {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(key),DIRECTORY)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        } catch(_:Exception) { error="系统未提供打开方式，请在系统文件管理器中按上方路径查找。" }
                    }) { Text("用系统文件管理器打开") }
                }
                !phone -> AccessSettings(false)
                deleted -> Text("核对内容后可恢复整个文件夹。")
                naming -> OutlinedTextField(value,{value=it},label={Text("新文件夹名称")},singleLine=true,
                    isError=!validMoveName(value),supportingText={Text("只修改名称，文件一起保留。")})
                else -> {
                    PhoneDirectoryPicker("移动到其他文件夹",true) { prepare(FolderAction.MOVE,it.toString()) }
                    OutlinedButton(modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),onClick={naming=true}) {
                        Icon(Icons.Rounded.Edit,null);Text(" 重命名")
                    }
                    OutlinedButton(modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),
                        colors=ButtonDefaults.outlinedButtonColors(contentColor=c.error),
                        onClick={prepare(FolderAction.TRASH)}) {
                        Icon(Icons.Rounded.DeleteOutline,null);Text(" 删除到回收站")
                    }
                }
            }
            if(error.isNotEmpty()) Text(error,color=c.error)
        }
    },confirmButton={
        when {
            task!=null -> Button(enabled=!checking,onClick={work { catalog.commit(task);done(task) }}) { Text("确认${task.action.title}") }
            naming -> Button(enabled=!checking && validMoveName(value),onClick={prepare(FolderAction.RENAME,value)}) { Text("查看新位置") }
            deleted && phone -> Button(enabled=!checking,onClick={prepare(FolderAction.RESTORE)}) { Text("核对并恢复") }
        }
    },dismissButton={TextButton(enabled=!checking,onClick={ if(task!=null) change=null else if(naming) naming=false else close() }) { Text("取消") }})
}
