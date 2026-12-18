package com.dormsign.app.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.dormsign.app.BuildConfig
import com.dormsign.app.R
import com.dormsign.app.core.geo.CoordType
import com.dormsign.app.data.AppDarkMode
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.AppThemeStyle
import com.dormsign.app.data.SavedClassroom
import com.dormsign.app.ui.MainUiState
import com.dormsign.app.ui.MainViewModel
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ClassroomsAndSettingsScreen(
    viewModel: MainViewModel,
    appState: AppStateData,
    uiState: MainUiState
) {
    val context = LocalContext.current
    var editingRoom by remember { mutableStateOf<SavedClassroom?>(null) }
    var showAddManualDialog by remember { mutableStateOf(false) }
    var showGpsSaveDialog by remember { mutableStateOf(false) }
    var showDisclaimerDialog by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.toggleMonitorService(true)
    }
    val locationPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) {
            showGpsSaveDialog = true
        }
    }

    val settings = appState.monitorSettings

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("教室坐标与系统设置", fontWeight = FontWeight.Bold) }
        )
        MonoTopBarDivider()

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("外观与视觉主题", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = monoCardBorder(strong = true),
                    colors = monoCardColors(),
                    elevation = monoCardElevation()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("视觉风格", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = appState.themeStyle == AppThemeStyle.MONOCHROME_LINE,
                                onClick = { viewModel.updateThemeStyle(AppThemeStyle.MONOCHROME_LINE) },
                                label = { Text("黑白线条解构") }
                            )
                            FilterChip(
                                selected = appState.themeStyle == AppThemeStyle.DYNAMIC_COLOR,
                                onClick = { viewModel.updateThemeStyle(AppThemeStyle.DYNAMIC_COLOR) },
                                label = { Text("Material You 动态") }
                            )
                        }
                        Text("明暗模式", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                AppDarkMode.SYSTEM to "跟随系统",
                                AppDarkMode.LIGHT to "纯白浅色",
                                AppDarkMode.DARK to "纯粹暗黑"
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = appState.darkMode == mode,
                                    onClick = { viewModel.updateDarkMode(mode) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Text(
                            "黑白线条解构采用锐几何直角、1dp 结构线框与等宽编排，呈现极简印刷感。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text("常用教室坐标（纯本地 BD-09，无需百度地图）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            if (hasFine || hasCoarse) {
                                showGpsSaveDialog = true
                            } else {
                                locationPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("采集当前教室")
                    }
                    OutlinedButton(
                        onClick = {
                            editingRoom = null
                            showAddManualDialog = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("手动填坐标")
                    }
                }
            }

            if (appState.classrooms.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        border = monoCardBorder(),
                        colors = monoCardColors(),
                        elevation = monoCardElevation()
                    ) {
                        Text(
                            text = "暂无收藏教室。在教室里点「采集当前教室」，或从高德/百度复制经纬度点「手动填坐标」，支持自动坐标转换。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(appState.classrooms, key = { it.id }) { room ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        border = monoCardBorder(),
                        colors = monoCardColors(),
                        elevation = monoCardElevation()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(room.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    room.address,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "BD-09: %.6f, %.6f".format(room.latitude, room.longitude),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = {
                                editingRoom = room
                                showAddManualDialog = true
                            }) {
                                Icon(Icons.Default.Edit, contentDescription = "编辑")
                            }
                            IconButton(onClick = { viewModel.deleteClassroom(room.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("后台监听与自动签到策略", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = monoCardBorder(),
                    colors = monoCardColors(),
                    elevation = monoCardElevation()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SettingSwitchRow(
                            title = "开启后台签到值守服务",
                            subtitle = "常驻前台通知，后台自动监听新签到",
                            checked = settings.isMonitorRunning,
                            onCheckedChange = { enable ->
                                if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.toggleMonitorService(enable)
                                }
                            }
                        )
                        HorizontalDivider()
                        SettingSwitchRow(
                            title = "课表时段智能轮询（推荐）",
                            subtitle = "仅在上课前后时间段低频检测当堂课，绝不与官方学习通互踢",
                            checked = settings.enableLessonPolling,
                            onCheckedChange = { v -> viewModel.updateMonitorSettings { it.copy(enableLessonPolling = v) } }
                        )
                        if (settings.enableLessonPolling) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(15, 20, 30, 60).forEach { sec ->
                                    FilterChip(
                                        selected = settings.pollIntervalSeconds == sec,
                                        onClick = { viewModel.updateMonitorSettings { it.copy(pollIntervalSeconds = sec) } },
                                        label = { Text("每 ${sec} 秒") }
                                    )
                                }
                            }
                        }
                        HorizontalDivider()
                        SettingSwitchRow(
                            title = "环信 IM 实时推送（实验性）",
                            subtitle = "秒级感知群聊/课程签到；注意同账号可能与官方学习通 App 互踢",
                            checked = settings.enableImMonitor,
                            onCheckedChange = { v -> viewModel.updateMonitorSettings { it.copy(enableImMonitor = v) } }
                        )
                        HorizontalDivider()
                        SettingSwitchRow(
                            title = "发现签到后全自动执行",
                            subtitle = "开启：支持的签到直接帮全寝室签完；关闭：仅弹通知，点击按钮一键签",
                            checked = settings.enableAutoSign,
                            onCheckedChange = { v -> viewModel.updateMonitorSettings { it.copy(enableAutoSign = v) } }
                        )
                    }
                }
            }

            item {
                Text("作业与考试 DDL 后台提醒", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = monoCardBorder(),
                    colors = monoCardColors(),
                    elevation = monoCardElevation()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SettingSwitchRow(
                            title = "定时扫描作业与考试截止时间",
                            subtitle = "在截止前 24 小时、6 小时、1 小时发送高优先级提醒通知",
                            checked = settings.enableDeadlineSync,
                            onCheckedChange = { v -> viewModel.updateMonitorSettings { it.copy(enableDeadlineSync = v) } }
                        )
                        if (settings.enableDeadlineSync) {
                            Text("扫描频率", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1, 3, 6, 12).forEach { hours ->
                                    FilterChip(
                                        selected = settings.deadlineSyncIntervalHours == hours,
                                        onClick = { viewModel.updateMonitorSettings { it.copy(deadlineSyncIntervalHours = hours) } },
                                        label = { Text("每 ${hours} 小时") }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("关于与开源致谢", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }

            item {
                val isMono = LocalIsMonoLineTheme.current
                val avatarShape = if (isMono) RoundedCornerShape(4.dp) else CircleShape
                val authorEmail = "imissyou1001nights@gmail.com"
                val openUrl: (String) -> Unit = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                }
                val contactByEmail: () -> Unit = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Author Email", authorEmail))
                    val openedMail = runCatching {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$authorEmail")))
                    }.isSuccess
                    Toast.makeText(
                        context,
                        if (openedMail) "已复制邮箱并打开邮件客户端" else "已复制邮箱：$authorEmail",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    border = monoCardBorder(strong = true),
                    colors = monoCardColors(),
                    elevation = monoCardElevation()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.author_avatar),
                                contentDescription = "作者头像",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(avatarShape)
                                    .border(
                                        width = if (isMono) 1.25.dp else 1.dp,
                                        color = if (isMono) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
                                        shape = avatarShape
                                    )
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Glennado",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Pleiades v${BuildConfig.VERSION_NAME} 开发者",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "GNU AGPL-3.0 开源协议 · 纯本地零后端",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        HorizontalDivider()

                        AuthorContactRow(
                            icon = Icons.Default.Code,
                            label = "GitHub",
                            value = "github.com/Glennado",
                            trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                            onClick = { openUrl("https://github.com/Glennado") }
                        )
                        HorizontalDivider()
                        AuthorContactRow(
                            icon = Icons.Default.Email,
                            label = "联系邮箱",
                            value = authorEmail,
                            trailingIcon = Icons.Default.ContentCopy,
                            onClick = contactByEmail
                        )

                        HorizontalDivider()

                        Text(
                            text = "上游项目与致谢声明",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "本项目在研发过程中参考或复用了以下优秀开源项目的协议思路与资源，特此诚挚致谢：",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        UpstreamCreditRow(
                            name = "ChaoxingSignFaker (@aquamarine5)",
                            license = "AGPL-3.0",
                            desc = "超星学习通签到协议思路及端侧滑块验证码 ONNX 模型资源",
                            onClick = { openUrl("https://github.com/aquamarine5/ChaoxingSignFaker") }
                        )
                        HorizontalDivider()
                        UpstreamCreditRow(
                            name = "tjustb-authsys (@Airmole)",
                            license = "GPL-3.0-or-later",
                            desc = "北京科技大学天津学院统一身份认证（CAS）协议参考",
                            onClick = { openUrl("https://github.com/Airmole/tjustb-authsys") }
                        )
                        HorizontalDivider()
                        UpstreamCreditRow(
                            name = "tjustb-edusys (@Airmole)",
                            license = "GPL-3.0-or-later",
                            desc = "强智教务系统课表、成绩、空教室与培养方案接口参考",
                            onClick = { openUrl("https://github.com/Airmole/tjustb-edusys") }
                        )
                        HorizontalDivider()
                        UpstreamCreditRow(
                            name = "tjustb-libsp (@Airmole)",
                            license = "GPL-3.0-or-later",
                            desc = "超星 LibSP 图书馆馆藏检索与借阅续借接口参考",
                            onClick = { openUrl("https://github.com/Airmole/tjustb-libsp") }
                        )
                        HorizontalDivider()
                        UpstreamCreditRow(
                            name = "shellbox-uniapp (@Airmole)",
                            license = "MIT",
                            desc = "贝壳小盒子校园工具功能架构与交互参考",
                            onClick = { openUrl("https://github.com/Airmole/shellbox-uniapp") }
                        )

                        HorizontalDivider()

                        OutlinedButton(
                            onClick = { showDisclaimerDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("查看用户协议与免责声明")
                        }
                    }
                }
            }
        }
    }

    if (showDisclaimerDialog) {
        Dialog(
            onDismissRequest = { showDisclaimerDialog = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            DisclaimerScreen(
                isReadOnly = true,
                onAccept = { showDisclaimerDialog = false },
                onExit = { showDisclaimerDialog = false }
            )
        }
    }

    if (showAddManualDialog) {
        ClassroomManualDialog(
            initial = editingRoom,
            onSave = { name, addr, lat, lng, type ->
                viewModel.saveClassroom(editingRoom?.id, name, addr, lat, lng, type)
                showAddManualDialog = false
            },
            onDismiss = { showAddManualDialog = false }
        )
    }

    if (showGpsSaveDialog) {
        GpsCaptureDialog(
            isLocating = uiState.isLocatingGps,
            onCapture = { name, addr ->
                viewModel.captureCurrentGpsAsClassroom(name, addr) {
                    showGpsSaveDialog = false
                }
            },
            onDismiss = { showGpsSaveDialog = false }
        )
    }
}

@Composable
private fun AuthorContactRow(
    icon: ImageVector,
    label: String,
    value: String,
    trailingIcon: ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        Icon(
            imageVector = trailingIcon,
            contentDescription = label,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun UpstreamCreditRow(
    name: String,
    license: String,
    desc: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = "$name · $license",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = "打开项目主页",
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassroomManualDialog(
    initial: SavedClassroom?,
    onSave: (String, String, Double, Double, CoordType) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var address by remember { mutableStateOf(initial?.address.orEmpty()) }
    var latText by remember { mutableStateOf(initial?.latitude?.toString().orEmpty()) }
    var lngText by remember { mutableStateOf(initial?.longitude?.toString().orEmpty()) }
    var sourceType by remember { mutableStateOf(if (initial != null) CoordType.BD09 else CoordType.GCJ02) }

    val parsedLat = latText.trim().toDoubleOrNull()
    val parsedLng = lngText.trim().toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "手动添加教室坐标" else "编辑教室坐标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("教室简称（如：一教 302）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("签到显示地址（如：XX大学第一教学楼）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("输入坐标所属坐标系（保存时自动转 BD-09）", style = MaterialTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CoordType.entries.forEach { ct ->
                        FilterChip(
                            selected = sourceType == ct,
                            onClick = { sourceType = ct },
                            label = { Text(ct.label) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("纬度 Lat") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lngText,
                        onValueChange = { lngText = it },
                        label = { Text("经度 Lng") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, address, parsedLat!!, parsedLng!!, sourceType) },
                enabled = name.isNotBlank() && parsedLat != null && parsedLng != null
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun GpsCaptureDialog(
    isLocating: Boolean,
    onCapture: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("一键采集当前教室坐标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "调用手机原生系统定位获取当前经纬度，并自动转换为学习通所需的 BD-09 坐标保存。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("教室名称（如：理学楼 201）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("显示地址（可留空同教室名）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCapture(name, address) },
                enabled = !isLocating && name.isNotBlank()
            ) {
                if (isLocating) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("定位中...")
                } else {
                    Text("立即采集并保存")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
