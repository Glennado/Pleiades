package com.dormsign.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dormsign.app.core.protocol.DeadlineApi
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.DormAccount
import com.dormsign.app.ui.MainUiState
import com.dormsign.app.ui.MainViewModel
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DormMembersScreen(
    viewModel: MainViewModel,
    appState: AppStateData,
    uiState: MainUiState
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var pendingFaceUploadPhone by remember { mutableStateOf<String?>(null) }

    val facePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        val phone = pendingFaceUploadPhone
        if (uris.isNotEmpty() && !phone.isNullOrBlank()) {
            viewModel.uploadAccountFaceUris(phone, uris)
        }
        pendingFaceUploadPhone = null
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("寝室成员", fontWeight = FontWeight.Bold)
                            Text(
                                "每账号自动分配独立设备指纹与设备码",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { showLogsDialog = true }) {
                            Icon(Icons.Default.History, contentDescription = "签到记录")
                        }
                    }
                )
                MonoTopBarDivider()
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "添加室友")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(appState.accounts, key = { it.phone }) { account ->
                MemberCard(
                    account = account,
                    onSetPrimary = { viewModel.setPrimaryAccount(account.phone) },
                    onToggleAuto = { viewModel.toggleAccountAutoSign(account.phone, it) },
                    onSelectSchool = { fid -> viewModel.updateAccountSchool(account.phone, fid) },
                    onFetchProfileFace = { viewModel.fetchAccountProfileFace(account.phone) },
                    onPickFacePhoto = {
                        pendingFaceUploadPhone = account.phone
                        facePhotoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onClearFacePool = { viewModel.clearAccountFacePool(account.phone) },
                    onDelete = { viewModel.removeAccount(account.phone) }
                )
            }
            item { Spacer(Modifier.height(64.dp)) }
        }
    }

    if (showAddDialog) {
        AddRoommateDialog(
            isBusy = uiState.isAuthBusy,
            onConfirm = { phone, pwd ->
                viewModel.loginAccount(phone, pwd, asPrimary = false) {
                    showAddDialog = false
                }
            },
            onDismiss = { showAddDialog = false }
        )
    }

    if (showLogsDialog) {
        SignLogsDialog(
            logs = appState.signLogs,
            onClear = { viewModel.clearSignLogs() },
            onDismiss = { showLogsDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberCard(
    account: DormAccount,
    onSetPrimary: () -> Unit,
    onToggleAuto: (Boolean) -> Unit,
    onSelectSchool: (Int) -> Unit,
    onFetchProfileFace: () -> Unit,
    onPickFacePhoto: () -> Unit,
    onClearFacePool: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        border = monoCardBorder(strong = account.isPrimary),
        colors = monoCardColors(),
        elevation = monoCardElevation()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = account.name.ifBlank { account.phone },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (account.isPrimary) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Default.Star,
                                contentDescription = "主账号",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(" 主账号", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Text(
                        text = "${account.phone} · 机型 ${account.deviceModel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!account.isPrimary) {
                    TextButton(onClick = onSetPrimary) { Text("设为主号") }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("参与自动/一键批量签到", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = account.isAutoSignEnabled, onCheckedChange = onToggleAuto)
            }

            if (account.schools.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    account.schools.forEach { school ->
                        FilterChip(
                            selected = school.fid == account.fid,
                            onClick = { onSelectSchool(school.fid) },
                            label = { Text(school.name) }
                        )
                    }
                }
            }

            HorizontalDivider()

            val localFaceCount = account.localFacePaths.count { java.io.File(it).exists() }
            val hasCloudFace = !account.faceObjectId.isNullOrBlank()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                localFaceCount >= 2 -> "人脸照片池：已存 $localFaceCount 张（自动轮换+防重）"
                                localFaceCount == 1 -> "人脸照片池：已存 1 张（建议再添 2~3 张不同背景照）"
                                hasCloudFace -> "人脸照片：仅云端留存照（建议相册多选防环境异常）"
                                else -> "人脸照片池：未绑定"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                localFaceCount >= 2 -> MaterialTheme.colorScheme.primary
                                localFaceCount == 1 || hasCloudFace -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    if (localFaceCount > 0 || hasCloudFace) {
                        TextButton(onClick = onClearFacePool, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                            Text("清空", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onPickFacePhoto,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("相册多选添加", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onFetchProfileFace,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Face, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("拉取云端底照", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddRoommateDialog(
    isBusy: Boolean,
    onConfirm: (phone: String, password: String) -> Unit,
    onDismiss: () -> Unit
) {
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加寝室室友账号") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "账号密码仅保存在本机，自动为其分配独立虚拟机型与设备码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("室友手机号") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("学习通密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(phone, password) },
                enabled = !isBusy && phone.isNotBlank() && password.length >= 8
            ) {
                if (isBusy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("验证并添加")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun SignLogsDialog(
    logs: List<com.dormsign.app.data.SignLogEntry>,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("最近签到日志 (${logs.size})") },
        text = {
            if (logs.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                    Text("暂无签到记录")
                }
            } else {
                LazyColumn(
                    modifier = Modifier.height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(logs, key = { it.id }) { log ->
                        Column {
                            Text(
                                text = "${log.accountName} · ${log.courseName} (${log.signTypeName})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${DeadlineApi.formatTimestamp(log.timestamp)} · ${log.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (log.isSuccess) Color(0xFF16A34A) else MaterialTheme.colorScheme.error
                            )
                            HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            if (logs.isNotEmpty()) {
                TextButton(onClick = onClear) { Text("清空") }
            }
        }
    )
}
