package com.dormsign.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dormsign.app.core.geo.CoordTransform
import com.dormsign.app.core.geo.CoordType
import com.dormsign.app.core.im.ChaoxingImManager
import com.dormsign.app.core.protocol.CourseInfo
import com.dormsign.app.core.protocol.DeadlineApi
import com.dormsign.app.core.protocol.SignActivityInfo
import com.dormsign.app.core.protocol.SignType
import com.dormsign.app.core.signer.QrCodePayload
import com.dormsign.app.core.signer.SignDetailInfo
import com.dormsign.app.core.signer.SignLocationParam
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.SavedClassroom
import com.dormsign.app.ui.ActiveSignSheetState
import com.dormsign.app.ui.MainUiState
import com.dormsign.app.ui.MainViewModel
import com.dormsign.app.ui.components.QrScannerDialog
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoursesScreen(
    viewModel: MainViewModel,
    appState: AppStateData,
    uiState: MainUiState
) {
    val imState by ChaoxingImManager.connectionState.collectAsState()
    var showDirectQrScanner by remember { mutableStateOf(false) }
    var ruleEditingCourse by remember { mutableStateOf<CourseInfo?>(null) }

    val sortedCourses = remember(uiState.courses, appState.pinnedClassIds) {
        val pinnedSet = appState.pinnedClassIds.toSet()
        uiState.courses.filter { it.classId in pinnedSet } +
            uiState.courses.filter { it.classId !in pinnedSet }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("Pleiades", fontWeight = FontWeight.Bold)
                    appState.primaryAccount?.let {
                        Text(
                            text = "${it.name} · 寝室共 ${appState.accounts.size} 人",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            actions = {
                IconButton(onClick = { showDirectQrScanner = true }) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = "扫码直签")
                }
                IconButton(onClick = { viewModel.refreshCourses() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新课程")
                }
            }
        )
        MonoTopBarDivider()

        val isMono = LocalIsMonoLineTheme.current
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            border = monoCardBorder(strong = appState.monitorSettings.isMonitorRunning),
            elevation = monoCardElevation(),
            colors = if (isMono) {
                monoCardColors(emphasized = appState.monitorSettings.isMonitorRunning)
            } else {
                CardDefaults.cardColors(
                    containerColor = if (appState.monitorSettings.isMonitorRunning) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                )
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (appState.monitorSettings.isMonitorRunning) "后台值守运行中" else "后台值守未开启",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        val detailText = buildString {
                            if (appState.monitorSettings.enableLessonPolling) append("课表轮询 ")
                            if (appState.monitorSettings.enableImMonitor) append("· $imState ")
                            append(if (appState.monitorSettings.enableAutoSign) "· 自动签" else "· 通知一键签")
                        }
                        Text(detailText, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Switch(
                    checked = appState.monitorSettings.isMonitorRunning,
                    onCheckedChange = { viewModel.toggleMonitorService(it) }
                )
            }
        }

        if (uiState.isLoadingCourses && sortedCourses.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (uiState.currentLessonCourses.isNotEmpty()) {
                    item {
                        Text(
                            text = "当前时段课程",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    items(uiState.currentLessonCourses, key = { "cur_${it.classId}" }) { course ->
                        CourseCard(
                            course = course,
                            isPinned = course.classId in appState.pinnedClassIds,
                            boundClassroom = appState.courseRules[course.classId]?.defaultClassroomId
                                ?.let { id -> appState.classrooms.firstOrNull { it.id == id } },
                            autoEnabled = appState.courseRules[course.classId]?.autoSignEnabled ?: true,
                            isHighlight = true,
                            onClick = { viewModel.openCourseActivities(course) },
                            onTogglePin = { viewModel.togglePinCourse(course.classId) },
                            onEditRule = { ruleEditingCourse = course }
                        )
                    }
                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    }
                }

                items(sortedCourses, key = { it.classId }) { course ->
                    CourseCard(
                        course = course,
                        isPinned = course.classId in appState.pinnedClassIds,
                        boundClassroom = appState.courseRules[course.classId]?.defaultClassroomId
                            ?.let { id -> appState.classrooms.firstOrNull { it.id == id } },
                        autoEnabled = appState.courseRules[course.classId]?.autoSignEnabled ?: true,
                        isHighlight = false,
                        onClick = { viewModel.openCourseActivities(course) },
                        onTogglePin = { viewModel.togglePinCourse(course.classId) },
                        onEditRule = { ruleEditingCourse = course }
                    )
                }
            }
        }
    }

    if (showDirectQrScanner) {
        QrScannerDialog(
            title = "扫描学习通签到二维码",
            continuous = false,
            onScanned = { raw -> viewModel.openSignFromScannedQr(raw) },
            onDismiss = { showDirectQrScanner = false }
        )
    }

    ruleEditingCourse?.let { course ->
        CourseRuleDialog(
            course = course,
            classrooms = appState.classrooms,
            initialRoomId = appState.courseRules[course.classId]?.defaultClassroomId,
            initialAuto = appState.courseRules[course.classId]?.autoSignEnabled ?: true,
            onSave = { roomId, auto ->
                viewModel.updateCourseRule(course, roomId, auto)
                ruleEditingCourse = null
            },
            onDismiss = { ruleEditingCourse = null }
        )
    }

    uiState.selectedCourse?.let { course ->
        CourseActivitiesDialog(
            course = course,
            activities = uiState.selectedCourseSigns,
            isLoading = uiState.isLoadingSigns,
            onSelectActivity = { act ->
                viewModel.closeCourseActivities()
                viewModel.openSignSheet(act)
            },
            onDismiss = { viewModel.closeCourseActivities() }
        )
    }

    uiState.activeSignSheet?.let { sheet ->
        SignExecutionDialog(
            sheet = sheet,
            appState = appState,
            onExecute = { accounts, loc, photoUri, gesture, pwd, qr, overrideFaceUri ->
                viewModel.executeBatchSign(accounts, loc, photoUri, gesture, pwd, qr, overrideFaceUri)
            },
            onDismiss = { viewModel.closeSignSheet() }
        )
    }
}

@Composable
private fun CourseCard(
    course: CourseInfo,
    isPinned: Boolean,
    boundClassroom: SavedClassroom?,
    autoEnabled: Boolean,
    isHighlight: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onEditRule: () -> Unit
) {
    val isMono = LocalIsMonoLineTheme.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        border = monoCardBorder(strong = isHighlight),
        elevation = monoCardElevation(),
        colors = if (isMono) {
            monoCardColors(emphasized = isHighlight)
        } else if (isHighlight) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            CardDefaults.cardColors()
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = course.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        if (course.teacher.isNotBlank()) append(course.teacher)
                        if (boundClassroom != null) {
                            if (isNotEmpty()) append(" · ")
                            append("默认教室: ${boundClassroom.name}")
                        }
                        if (!autoEnabled) {
                            if (isNotEmpty()) append(" · ")
                            append("关闭自动签")
                        }
                    }.ifBlank { "点击查看签到活动" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onEditRule) {
                Icon(Icons.Default.Tune, contentDescription = "课程规则")
            }
            IconButton(onClick = onTogglePin) {
                Icon(
                    imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = "置顶",
                    tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CourseRuleDialog(
    course: CourseInfo,
    classrooms: List<SavedClassroom>,
    initialRoomId: String?,
    initialAuto: Boolean,
    onSave: (String?, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedRoomId by remember { mutableStateOf(initialRoomId) }
    var autoSign by remember { mutableStateOf(initialAuto) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("《${course.name}》签到规则", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("允许后台自动签到")
                    Switch(checked = autoSign, onCheckedChange = { autoSign = it })
                }
                HorizontalDivider()
                Text("绑定默认常用教室（用于自动位置签到）", style = MaterialTheme.typography.labelMedium)
                if (classrooms.isEmpty()) {
                    Text(
                        "尚未收藏常用教室，请先前往「教室与设置」添加。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = selectedRoomId == null,
                            onClick = { selectedRoomId = null },
                            label = { Text("不绑定（优先用老师围栏或默认第一间）") }
                        )
                        classrooms.forEach { room ->
                            FilterChip(
                                selected = selectedRoomId == room.id,
                                onClick = { selectedRoomId = room.id },
                                label = { Text("${room.name} (${room.address})") }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onSave(selectedRoomId, autoSign) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun CourseActivitiesDialog(
    course: CourseInfo,
    activities: List<SignActivityInfo>,
    isLoading: Boolean,
    onSelectActivity: (SignActivityInfo) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(course.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
            } else if (activities.isEmpty()) {
                Text("该课程暂无签到活动")
            } else {
                val isMono = LocalIsMonoLineTheme.current
                LazyColumn(
                    modifier = Modifier.height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(activities.take(20), key = { it.activeId }) { act ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectActivity(act) },
                            border = monoCardBorder(strong = act.isOngoing || act.isSignedBySelf),
                            elevation = monoCardElevation(),
                            colors = if (isMono) {
                                monoCardColors(emphasized = act.isOngoing)
                            } else {
                                CardDefaults.cardColors(
                                    containerColor = when {
                                        act.isSignedBySelf -> Color(0xFFDCFCE7)
                                        act.isOngoing -> MaterialTheme.colorScheme.primaryContainer
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    }
                                )
                            }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        act.title.ifBlank { act.signType.displayName },
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = when {
                                            act.isSignedBySelf -> "已签到"
                                            act.isOngoing -> "进行中"
                                            else -> "已结束"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = when {
                                            act.isSignedBySelf -> if (isMono) MaterialTheme.colorScheme.primary else Color(0xFF15803D)
                                            act.isOngoing -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append(act.signType.displayName)
                                        if (act.startTime > 0L) {
                                            append(" · ")
                                            append(DeadlineApi.formatTimestamp(act.startTime))
                                        }
                                        if (act.attendNum != null) {
                                            append(" · 已签 ")
                                            append(act.attendNum)
                                            if (act.releaseNum != null && act.releaseNum > 0) {
                                                append("/${act.releaseNum}")
                                            }
                                            append("人")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignExecutionDialog(
    sheet: ActiveSignSheetState,
    appState: AppStateData,
    onExecute: (
        selectedAccounts: List<com.dormsign.app.data.DormAccount>,
        location: SignLocationParam?,
        photoUri: Uri?,
        gestureCode: String?,
        passwordCode: String?,
        qrPayload: QrCodePayload?,
        overrideFaceUri: Uri?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedMap = remember(appState.accounts) {
        mutableStateMapOf<String, Boolean>().apply {
            appState.accounts.forEach { put(it.phone, true) }
        }
    }
    var gestureInput by remember(sheet.autoGestureCode) { mutableStateOf(sheet.autoGestureCode) }
    var passwordInput by remember { mutableStateOf("") }
    var pickedPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var overrideFaceUri by remember(sheet.activity.activeId) { mutableStateOf<Uri?>(null) }
    var showQrScanner by remember { mutableStateOf(false) }
    var isSupplementingRoommates by remember(sheet.activity.activeId) { mutableStateOf(false) }

    val detail = sheet.detail
    val signedPhones = remember(sheet.outcomes) {
        sheet.outcomes.filter { it.isOk }.map { it.accountPhone }.toSet()
    }
    val allOutcomesOk = sheet.outcomes.isNotEmpty() && sheet.outcomes.all { it.isOk }
    val showSignedSuccessView = !sheet.isSigning &&
        !isSupplementingRoommates &&
        (allOutcomesOk || sheet.activity.isSignedBySelf)

    LaunchedEffect(signedPhones) {
        signedPhones.forEach { phone -> selectedMap[phone] = false }
    }

    LaunchedEffect(sheet.isSigning, allOutcomesOk) {
        if (!sheet.isSigning && allOutcomesOk) {
            isSupplementingRoommates = false
        }
    }

    val needLocation = detail != null && (detail.signType == SignType.LOCATION || detail.isPositionRequired)
    val boundRoom = appState.courseRules[sheet.activity.classId]?.defaultClassroomId
        ?.let { id -> appState.classrooms.firstOrNull { it.id == id } }
        ?: appState.classrooms.firstOrNull()

    var useTeacherFence by remember(detail) { mutableStateOf(detail?.hasTeacherFence == true) }
    var chosenRoom by remember(boundRoom) { mutableStateOf(boundRoom) }
    var customLat by remember { mutableStateOf("") }
    var customLng by remember { mutableStateOf("") }
    var customAddr by remember { mutableStateOf("教室") }
    var customCoordType by remember { mutableStateOf(CoordType.GCJ02) }
    var useCustomCoord by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pickedPhotoUri = uri
    }
    val overrideFacePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) overrideFaceUri = uri
    }

    LaunchedEffect(sheet.autoGestureCode) {
        if (sheet.autoGestureCode.isNotBlank() && gestureInput.isBlank()) {
            gestureInput = sheet.autoGestureCode
        }
    }

    fun resolveCurrentLocation(): SignLocationParam? {
        if (!needLocation) return null
        if (useTeacherFence && detail?.hasTeacherFence == true) {
            return SignLocationParam(
                latitude = detail.teacherLat!!,
                longitude = detail.teacherLng!!,
                address = chosenRoom?.address ?: "教室签到点"
            )
        }
        if (useCustomCoord) {
            val lat = customLat.toDoubleOrNull() ?: return null
            val lng = customLng.toDoubleOrNull() ?: return null
            val bd = CoordTransform.toBd09(lat, lng, customCoordType)
            return SignLocationParam(bd.latitude, bd.longitude, customAddr.ifBlank { "自定义位置" })
        }
        return chosenRoom?.let { SignLocationParam(it.latitude, it.longitude, it.address.ifBlank { it.name }) }
    }

    val isMono = LocalIsMonoLineTheme.current
    val okTint = if (isMono) MaterialTheme.colorScheme.primary else Color(0xFF16A34A)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 24.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = if (isMono) BorderStroke(1.25.dp, MaterialTheme.colorScheme.outline) else null,
            tonalElevation = if (isMono) 0.dp else 6.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "${sheet.activity.courseName} · ${detail?.signType?.displayName ?: "加载中"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                if (sheet.isLoadingDetail) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator() }
                } else if (sheet.error != null && detail == null) {
                    Text(sheet.error, color = MaterialTheme.colorScheme.error)
                } else if (detail != null && showSignedSuccessView) {
                    val unsignedRoommates = appState.accounts.filter { it.phone !in signedPhones }
                    val endTimeMs = detail.endTime ?: sheet.activity.endTime
                    val isStillOngoing = (detail.status ?: sheet.activity.status) == 1 &&
                        (endTimeMs == null || System.currentTimeMillis() < endTimeMs)

                    SignSuccessSummaryView(
                        sheet = sheet,
                        detail = detail,
                        totalDormAccounts = appState.accounts.size,
                        signedDormCount = signedPhones.size
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (unsignedRoommates.isNotEmpty() && isStillOngoing) {
                            Arrangement.SpaceBetween
                        } else {
                            Arrangement.End
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (unsignedRoommates.isNotEmpty() && isStillOngoing) {
                            TextButton(
                                onClick = {
                                    appState.accounts.forEach { acc ->
                                        selectedMap[acc.phone] = acc.phone !in signedPhones
                                    }
                                    isSupplementingRoommates = true
                                }
                            ) {
                                Text("为其余 ${unsignedRoommates.size} 位室友补签")
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text("关闭")
                        }
                    }
                } else if (detail != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (detail.isFaceRequired) AssistChip(onClick = {}, label = { Text("需人脸校验") })
                        if (detail.isCaptchaRequired) AssistChip(onClick = {}, label = { Text("含滑块(AI自动解)") })
                        if (detail.isPhotoRequired) AssistChip(onClick = {}, label = { Text("需拍照上传") })
                        if (detail.hasTeacherFence) {
                            AssistChip(
                                onClick = {},
                                label = { Text("老师围栏半径 ${detail.locationRange ?: 0}m") }
                            )
                        }
                    }

                    if (needLocation) {
                        Card(
                            border = monoCardBorder(),
                            elevation = monoCardElevation(),
                            colors = if (isMono) monoCardColors() else CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("签到坐标选择（自动转 BD-09 + 随机微偏移）", style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (detail.hasTeacherFence) {
                                        FilterChip(
                                            selected = useTeacherFence && !useCustomCoord,
                                            onClick = {
                                                useTeacherFence = true
                                                useCustomCoord = false
                                            },
                                            leadingIcon = { Icon(Icons.Default.LocationOn, null, Modifier.size(16.dp)) },
                                            label = { Text("老师围栏中心点") }
                                        )
                                    }
                                    appState.classrooms.forEach { room ->
                                        FilterChip(
                                            selected = !useTeacherFence && !useCustomCoord && chosenRoom?.id == room.id,
                                            onClick = {
                                                useTeacherFence = false
                                                useCustomCoord = false
                                                chosenRoom = room
                                            },
                                            label = { Text(room.name) }
                                        )
                                    }
                                    FilterChip(
                                        selected = useCustomCoord,
                                        onClick = {
                                            useCustomCoord = true
                                            useTeacherFence = false
                                        },
                                        label = { Text("临时自定义") }
                                    )
                                }
                                if (useCustomCoord) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        CoordType.entries.forEach { ct ->
                                            FilterChip(
                                                selected = customCoordType == ct,
                                                onClick = { customCoordType = ct },
                                                label = { Text(ct.label) }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = customLat,
                                            onValueChange = { customLat = it },
                                            label = { Text("纬度") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = customLng,
                                            onValueChange = { customLng = it },
                                            label = { Text("经度") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    OutlinedTextField(
                                        value = customAddr,
                                        onValueChange = { customAddr = it },
                                        label = { Text("签到显示地址") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    if (detail.signType == SignType.GESTURE) {
                        OutlinedTextField(
                            value = gestureInput,
                            onValueChange = { gestureInput = it },
                            label = {
                                Text(
                                    if (sheet.autoGestureCode.isNotBlank()) "手势码（已自动获取）"
                                    else "手势顺序码（1~9）"
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (detail.signType == SignType.PASSWORD) {
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("输入 ${detail.numberCount} 位签到码") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (detail.signType == SignType.CLICK_OR_PHOTO && detail.isPhotoRequired) {
                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (pickedPhotoUri != null) "已选照片（点击重选）" else "从相册选择照片（自动防重复处理）")
                        }
                    }

                    if (detail.isFaceRequired) {
                        OutlinedButton(
                            onClick = {
                                overrideFacePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (overrideFaceUri != null) "已临时指定本次人脸照（点击重选）"
                                else "人脸防重：默认轮换照片池（点此可临时选新图）"
                            )
                        }
                    }

                    HorizontalDivider()
                    Text("勾选参与本次签到的寝室成员", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        appState.accounts.forEach { acc ->
                            val outcome = sheet.outcomes.firstOrNull { it.accountPhone == acc.phone }
                            val alreadyOk = outcome?.isOk == true
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !alreadyOk) {
                                        selectedMap[acc.phone] = !(selectedMap[acc.phone] ?: true)
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = if (alreadyOk) false else (selectedMap[acc.phone] ?: true),
                                    enabled = !alreadyOk,
                                    onCheckedChange = { if (!alreadyOk) selectedMap[acc.phone] = it }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = acc.name.ifBlank { acc.phone } + if (acc.isPrimary) " (我)" else "",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (outcome != null) {
                                        Text(
                                            text = outcome.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (outcome.isOk) okTint else MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                if (outcome != null) {
                                    Icon(
                                        imageVector = if (outcome.isOk) Icons.Default.CheckCircle else Icons.Default.Error,
                                        contentDescription = null,
                                        tint = if (outcome.isOk) okTint else MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    val checkedAccounts = appState.accounts.filter {
                        selectedMap[it.phone] == true && it.phone !in signedPhones
                    }

                    if (detail.signType == SignType.QRCODE) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (sheet.initialQrPayload != null) {
                                Button(
                                    onClick = {
                                        onExecute(
                                            checkedAccounts,
                                            resolveCurrentLocation(),
                                            null,
                                            null,
                                            null,
                                            sheet.initialQrPayload,
                                            overrideFaceUri
                                        )
                                    },
                                    enabled = !sheet.isSigning && checkedAccounts.isNotEmpty(),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(if (sheet.isSigning) "签到执行中..." else "使用已扫二维码直接签到 (${checkedAccounts.size} 人)")
                                }
                            }
                            OutlinedButton(
                                onClick = { showQrScanner = true },
                                enabled = !sheet.isSigning && checkedAccounts.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(if (sheet.isSigning) "正在为全寝室签到..." else "连续扫码并为勾选成员签到")
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                onExecute(
                                    checkedAccounts,
                                    resolveCurrentLocation(),
                                    pickedPhotoUri,
                                    gestureInput.takeIf { it.isNotBlank() },
                                    passwordInput.takeIf { it.isNotBlank() },
                                    null,
                                    overrideFaceUri
                                )
                            },
                            enabled = !sheet.isSigning && checkedAccounts.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (sheet.isSigning) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("签到执行中...")
                            } else {
                                Text("开始签到 (${checkedAccounts.size} 人)")
                            }
                        }
                    }
                }

                if (!showSignedSuccessView || detail == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isSupplementingRoommates) Arrangement.SpaceBetween else Arrangement.End
                    ) {
                        if (isSupplementingRoommates) {
                            TextButton(onClick = { isSupplementingRoommates = false }) {
                                Text("返回签到结果")
                            }
                        }
                        TextButton(onClick = onDismiss) {
                            Text("关闭")
                        }
                    }
                }
            }
        }
    }

    if (showQrScanner) {
        val checkedAccounts = appState.accounts.filter { selectedMap[it.phone] == true }
        val remainingAccounts = checkedAccounts.filter { acc ->
            sheet.outcomes.none { it.accountPhone == acc.phone && it.isOk }
        }
        QrScannerDialog(
            title = "对准教室二维码（待签 ${remainingAccounts.size} 人）",
            continuous = true,
            onScanned = { raw ->
                val payload = QrCodePayload.parse(raw) ?: return@QrScannerDialog
                if (!sheet.isSigning && remainingAccounts.isNotEmpty()) {
                    onExecute(
                        remainingAccounts,
                        resolveCurrentLocation(),
                        null,
                        null,
                        null,
                        payload,
                        overrideFaceUri
                    )
                }
            },
            onDismiss = { showQrScanner = false }
        )
    }
}

@Composable
private fun SignSuccessSummaryView(
    sheet: ActiveSignSheetState,
    detail: SignDetailInfo,
    totalDormAccounts: Int,
    signedDormCount: Int
) {
    val startTimeMs = detail.startTime ?: sheet.activity.startTime.takeIf { it > 0L }
    val endTimeMs = detail.endTime ?: sheet.activity.endTime
    val isStatusEnded = (detail.status ?: sheet.activity.status) != 1

    var nowMs by remember(sheet.activity.activeId) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endTimeMs, isStatusEnded) {
        if (endTimeMs == null || isStatusEnded) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= endTimeMs) break
            delay(1000L)
        }
    }

    val countdownText = when {
        isStatusEnded -> "已结束"
        endTimeMs == null -> "进行中（无固定截止时间）"
        nowMs >= endTimeMs -> "已截止"
        else -> formatCountdown(endTimeMs - nowMs)
    }
    val isCountingDown = !isStatusEnded && endTimeMs != null && nowMs < endTimeMs

    val signName = detail.title.ifBlank { sheet.activity.title.ifBlank { detail.signType.displayName } }
    val attendNum = detail.attendNum ?: sheet.activity.attendNum
    val releaseNum = detail.releaseNum ?: sheet.activity.releaseNum
    val signedCountText = buildString {
        if (attendNum != null) {
            append("班级 $attendNum")
            if (releaseNum != null && releaseNum > 0) append(" / $releaseNum")
            append(" 人")
            if (totalDormAccounts > 1) append("（寝室 $signedDormCount/$totalDormAccounts 人）")
        } else {
            append("寝室 $signedDormCount / $totalDormAccounts 人")
        }
    }

    val okOutcomes = sheet.outcomes.filter { it.isOk }
    val resultSummary = when {
        okOutcomes.size > 1 -> "签到成功（${okOutcomes.size} 人已完成）"
        okOutcomes.size == 1 -> okOutcomes.first().message
        else -> "签到成功"
    }

    val isMono = LocalIsMonoLineTheme.current
    val successAccent = if (isMono) MaterialTheme.colorScheme.primary else Color(0xFF15803D)

    Card(
        modifier = Modifier.fillMaxWidth(),
        border = if (isMono) BorderStroke(1.25.dp, MaterialTheme.colorScheme.outline) else null,
        elevation = monoCardElevation(),
        colors = if (isMono) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        } else {
            CardDefaults.cardColors(containerColor = Color(0xFFDCFCE7))
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (isMono) MaterialTheme.colorScheme.onPrimary else Color(0xFF15803D),
                modifier = Modifier.size(30.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = resultSummary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isMono) MaterialTheme.colorScheme.onPrimary else Color(0xFF15803D)
                )
                Text(
                    text = "${sheet.activity.courseName} · ${detail.signType.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isMono) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else Color(0xFF166534)
                )
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        border = monoCardBorder(strong = isCountingDown),
        elevation = monoCardElevation(),
        colors = if (isMono) {
            monoCardColors(emphasized = isCountingDown)
        } else {
            CardDefaults.cardColors(
                containerColor = if (isCountingDown) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            )
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (isCountingDown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "签到时间倒计时",
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Text(
                text = countdownText,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (isCountingDown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        border = monoCardBorder(),
        elevation = monoCardElevation(),
        colors = if (isMono) monoCardColors() else CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SignInfoRow(label = "签到名称", value = signName)
            HorizontalDivider()
            SignInfoRow(label = "已签人数", value = signedCountText)
            HorizontalDivider()
            SignInfoRow(label = "开始时间", value = startTimeMs?.let { formatFullTime(it) } ?: "--")
            HorizontalDivider()
            SignInfoRow(label = "截止时间", value = endTimeMs?.let { formatFullTime(it) } ?: "无固定截止时间")
            HorizontalDivider()
            SignInfoRow(label = "签到结果", value = resultSummary, highlightColor = successAccent)
        }
    }

    if (sheet.outcomes.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("成员签到明细", style = MaterialTheme.typography.labelLarge)
            sheet.outcomes.forEach { outcome ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(outcome.accountName, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = outcome.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (outcome.isOk) successAccent else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (outcome.isOk) Icons.Default.CheckCircle else Icons.Default.Error,
                            contentDescription = null,
                            tint = if (outcome.isOk) successAccent else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInfoRow(
    label: String,
    value: String,
    highlightColor: Color? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = highlightColor ?: MaterialTheme.colorScheme.onSurface
        )
    }
}

private val FULL_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

private fun formatFullTime(ms: Long): String {
    val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
    return dt.format(FULL_TIME_FORMATTER)
}

private fun formatCountdown(remainMs: Long): String {
    val totalSec = (remainMs / 1000L).coerceAtLeast(0L)
    val days = totalSec / 86400L
    val hours = (totalSec % 86400L) / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return when {
        days > 0L -> "%d天 %02d:%02d:%02d".format(days, hours, minutes, seconds)
        hours > 0L -> "%02d:%02d:%02d".format(hours, minutes, seconds)
        else -> "%02d分 %02d秒".format(minutes, seconds)
    }
}
