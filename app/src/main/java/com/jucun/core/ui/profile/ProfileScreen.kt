
package com.jucun.core.ui.profile

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.jucun.core.ui.theme.*
import com.jucun.core.database.JucunDao
import com.jucun.core.database.UserProfile
import com.jucun.core.profile.ProfilePreferences
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    grants: () -> Unit,
    dao: JucunDao,
    onOpenFiles: () -> Unit,
    onOpenRules: () -> Unit,
    onUpdates: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember { ProfilePreferences(context) }

    // 当前主题颜色
    val colors = MaterialTheme.colorScheme

    val avatarUri by preferences.avatarUri.collectAsStateWithLifecycle(
        initialValue = null
    )

    var profile by remember { mutableStateOf<UserProfile?>(null) }
    var fileCount by remember { mutableIntStateOf(0) }
    var categoryCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var showEditDialog by remember { mutableStateOf(false) }

    var identities by remember { mutableStateOf("") }
    var majors by remember { mutableStateOf("") }
    var occupations by remember { mutableStateOf("") }
    var lifeAreas by remember { mutableStateOf("") }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult

        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
            // 文件提供器不支持持久授权时，仍尝试保存 URI
        }

        scope.launch {
            preferences.saveAvatar(uri.toString())
        }
    }

    fun chooseAvatar() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        imagePicker.launch(intent)
    }

    suspend fun loadData() {
        loading = true
        try {
            profile = dao.getUserProfile()

            fileCount = dao.recordedLocations()
            categoryCount = com.jucun.core.scanner.readRules(context).count { it.parent.isEmpty() }

            identities = profile?.identities.orEmpty()
            majors = profile?.majors.orEmpty()
            occupations = profile?.occupations.orEmpty()
            lifeAreas = profile?.lifeAreas.orEmpty()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        loadData()
    }

    Scaffold(
        containerColor = colors.background
    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {

            // 页面标题
            Text(
                text = "我的",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )

            // 个人资料卡片
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = colors.surface
                ),
                elevation = CardDefaults.cardElevation(0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(heroBrush())
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {

                    Box(contentAlignment = Alignment.BottomEnd) {

                        if (avatarUri != null) {
                            AsyncImage(
                                model = avatarUri,
                                contentDescription = "个人头像",
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape)
                                    .background(colors.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(52.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { chooseAvatar() },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colors.primary)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = "更换头像",
                                tint = colors.onPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Text(
                        text = "我的矩存",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface
                    )

                    Text(
                        text = "管理个人资料与文件偏好",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )

                    Spacer(Modifier.height(18.dp))

                    OutlinedButton(
                        onClick = { showEditDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = colors.primary
                        )
                    ) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )

                        Spacer(Modifier.width(6.dp))

                        Text("编辑个人资料")
                    }
                }
            }

            // 文件数据概览
            Text(
                text = "我的文件与分类",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatCard(
                    title = "已记录路径",
                    value = if (loading) "…" else fileCount.toString(),
                    icon = Icons.Default.Folder,
                    modifier = Modifier.weight(1f).clickable(onClick = onOpenFiles)
                )

                StatCard(
                    title = "一级分类",
                    value = if (loading) "…" else categoryCount.toString(),
                    icon = Icons.Default.Category,
                    modifier = Modifier.weight(1f).clickable(onClick = onOpenRules)
                )
            }

            Text("点按卡片浏览文件或管理分类规则",style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)

            // 个人信息
            Text(
                text = "个人信息",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = colors.surface
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp)
                ) {
                    InfoRow("身份", profile?.identities)
                    HorizontalDivider(color = colors.outlineVariant)

                    InfoRow("专业", profile?.majors)
                    HorizontalDivider(color = colors.outlineVariant)

                    InfoRow("职业", profile?.occupations)
                    HorizontalDivider(color = colors.outlineVariant)

                    InfoRow("生活领域", profile?.lifeAreas)
                }
            }

            // 快捷功能
            Text(
                text = "偏好与权限",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onBackground
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = colors.surface
                )
            ) {
                Column {
                    MenuRow("模型与更新",Icons.Default.SystemUpdateAlt,onUpdates)
                    MenuRow("目录权限",Icons.Default.Lock,grants)
                    MenuRow(
                        "应用设置",
                        Icons.Default.Settings,
                        onOpenSettings
                    )
                }
            }

            // 底部品牌
            Text(
                text = "矩存  ·  Jucun",
                modifier = Modifier.fillMaxWidth(),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    // 编辑个人资料弹窗
    if (showEditDialog) {
        AlertDialog(
            onDismissRequest = {
                showEditDialog = false
            },
            containerColor = colors.surface,
            titleContentColor = colors.onSurface,
            textContentColor = colors.onSurfaceVariant,
            title = {
                Text("编辑个人资料")
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ProfileInput("身份", identities) {
                        identities = it
                    }

                    ProfileInput("专业", majors) {
                        majors = it
                    }

                    ProfileInput("职业", occupations) {
                        occupations = it
                    }

                    ProfileInput("生活领域", lifeAreas) {
                        lifeAreas = it
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val newProfile = UserProfile(
                                id = 1,
                                identities = identities,
                                majors = majors,
                                occupations = occupations,
                                lifeAreas = lifeAreas,
                                updatedAt = System.currentTimeMillis()
                            )

                            dao.saveUserProfile(newProfile)
                            profile = newProfile
                            showEditDialog = false
                        }
                    }
                ) {
                    Text(
                        "保存",
                        color = colors.primary
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showEditDialog = false
                    }
                ) {
                    Text(
                        "取消",
                        color = colors.onSurfaceVariant
                    )
                }
            }
        )
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = colors.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AccentIcon(icon,if(icon==Icons.Default.Folder) Accent.Gold else Accent.Violet,36.dp)

            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface
            )

            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun InfoRow(
    title: String,
    value: String?
) {
    val colors = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = colors.onSurfaceVariant
        )

        Text(
            text = value?.takeIf { it.isNotBlank() } ?: "暂未填写",
            color = colors.onSurface
        )
    }
}

@Composable
private fun MenuRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AccentIcon(icon,Accent.Blue,34.dp)

        Spacer(Modifier.width(14.dp))

        Text(
            text = title,
            modifier = Modifier.weight(1f),
            color = colors.onSurface
        )

        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun ProfileInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(label)
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            cursorColor = MaterialTheme.colorScheme.primary
        )
    )
}
