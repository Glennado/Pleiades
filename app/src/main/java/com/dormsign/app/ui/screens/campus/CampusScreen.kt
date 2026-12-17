package com.dormsign.app.ui.screens.campus

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dormsign.app.core.campus.EdusysHtmlParser
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.CampusCourseCell
import com.dormsign.app.ui.CampusSubPage
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.PendingCampusCaptcha
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun CampusScreen(
    campusViewModel: CampusViewModel,
    appState: AppStateData,
    uiState: CampusUiState,
    onScheduleSynced: () -> Unit
) {
    BackHandler(enabled = uiState.activeSubPage != CampusSubPage.HOME) {
        campusViewModel.navigateHome()
    }

    when (uiState.activeSubPage) {
        CampusSubPage.HOME -> CampusHomeContent(
            campusViewModel = campusViewModel,
            appState = appState,
            uiState = uiState,
            onScheduleSynced = onScheduleSynced
        )
        CampusSubPage.TIMETABLE -> CampusTimetableScreen(
            campusViewModel = campusViewModel,
            appState = appState,
            uiState = uiState,
            onScheduleSynced = onScheduleSynced
        )
        CampusSubPage.SCORES -> CampusScoresScreen(
            campusViewModel = campusViewModel,
            appState = appState,
            uiState = uiState
        )
        CampusSubPage.CALENDAR -> CampusCalendarScreen(
            campusViewModel = campusViewModel,
            appState = appState,
            uiState = uiState
        )
        CampusSubPage.LIBRARY -> CampusLibraryScreen(
            campusViewModel = campusViewModel,
            appState = appState,
            uiState = uiState
        )
        CampusSubPage.CLASSROOMS -> CampusClassroomsScreen(
            campusViewModel = campusViewModel,
            appState = appState,
            uiState = uiState
        )
        CampusSubPage.TRAINING_PLAN -> CampusTrainingPlanScreen(
            campusViewModel = campusViewModel,
            appState = appState,
            uiState = uiState
        )
        CampusSubPage.PUBLIC_SCHEDULE -> CampusPublicScheduleScreen(
            campusViewModel = campusViewModel,
            uiState = uiState
        )
        CampusSubPage.EVALUATE -> CampusEvaluateScreen(
            campusViewModel = campusViewModel,
            uiState = uiState
        )
    }

    if (uiState.showLoginDialog) {
        CampusLoginDialog(
            schoolName = campusViewModel.schoolConfig.displayName,
            initialUsercode = appState.campusAccount?.usercode.orEmpty(),
            isBusy = uiState.isAuthBusy,
            onDismiss = { campusViewModel.dismissLoginDialog() },
            onSubmit = { u, p -> campusViewModel.loginCampus(u, p) }
        )
    }

    uiState.pendingCaptcha?.let { pending ->
        CampusCaptchaDialog(
            pending = pending,
            isBusy = uiState.isAuthBusy,
            onDismiss = { campusViewModel.dismissCaptcha() },
            onSubmit = { code -> campusViewModel.submitCaptcha(code) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CampusHomeContent(
    campusViewModel: CampusViewModel,
    appState: AppStateData,
    uiState: CampusUiState,
    onScheduleSynced: () -> Unit
) {
    val account = appState.campusAccount
    val cache = appState.campusCache
    val today = remember { LocalDate.now() }
    val currentWeek = remember(cache.calendar, today) {
        EdusysHtmlParser.currentWeekNumber(cache.calendar, today)
    }
    val todayCourses = remember(cache.courseTable.cells, currentWeek, today) {
        val dow = today.dayOfWeek.value
        cache.courseTable.cells
            .filter { cell ->
                cell.dayOfWeek == dow &&
                    (currentWeek == null || cell.weeks.isEmpty() || currentWeek in cell.weeks)
            }
            .sortedBy { it.slotIndex }
    }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("校园", fontWeight = FontWeight.Bold)
                    Text(
                        campusViewModel.schoolConfig.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            actions = {
                if (account != null) {
                    IconButton(
                        onClick = { campusViewModel.refreshAll() },
                        enabled = !uiState.isRefreshingAll
                    ) {
                        if (uiState.isRefreshingAll) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新全部教务数据")
                        }
                    }
                    IconButton(onClick = { showLogoutConfirm = true }) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "解绑统一认证")
                    }
                }
            }
        )
        MonoTopBarDivider()

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                if (account == null) {
                    Card(
                        border = monoCardBorder(strong = true),
                        colors = monoCardColors(emphasized = true),
                        elevation = monoCardElevation()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.AccountCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "绑定学校统一身份认证",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                "纯本地直连学校系统（无中转服务器），密码使用 Android Keystore 加密存储。绑定后可使用教务课表、成绩 GPA、教学周历，并支持将官方课表同步到自动签到。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Button(
                                onClick = { campusViewModel.openLoginDialog() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("立即绑定统一认证")
                            }
                        }
                    }
                } else {
                    Card(
                        border = monoCardBorder(strong = true),
                        colors = monoCardColors(emphasized = true),
                        elevation = monoCardElevation()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = account.studentName.ifBlank { account.usercode },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                val subtitle = buildList {
                                    add(account.usercode)
                                    if (account.college.isNotBlank()) add(account.college)
                                    if (account.className.isNotBlank()) add(account.className)
                                }.joinToString(" · ")
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                val weekText = if (currentWeek != null) {
                                    "第${currentWeek}周"
                                } else if (cache.calendar.weeks.isNotEmpty()) {
                                    "假期中"
                                } else {
                                    "已绑定"
                                }
                                Text(
                                    text = weekText,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    "核心服务",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CampusFeatureTile(
                        title = "我的课表",
                        subtitle = if (cache.courseTable.cells.isNotEmpty()) {
                            "${cache.courseTable.semester.ifBlank { "当前学期" }} · ${cache.courseTable.cells.size}节"
                        } else {
                            "周视图 · 单双周"
                        },
                        icon = Icons.Default.CalendarViewWeek,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (account == null) campusViewModel.openLoginDialog()
                            else campusViewModel.navigateTo(CampusSubPage.TIMETABLE)
                        }
                    )
                    CampusFeatureTile(
                        title = "成绩与 GPA",
                        subtitle = if (cache.scores.summary.officialGpa.isNotBlank()) {
                            "GPA ${cache.scores.summary.officialGpa} · AI分析"
                        } else if (cache.scores.items.isNotEmpty()) {
                            "已缓存 ${cache.scores.items.size} 门 · AI分析"
                        } else {
                            "学期加权 · AI分析"
                        },
                        icon = Icons.Default.Grade,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (account == null) campusViewModel.openLoginDialog()
                            else campusViewModel.navigateTo(CampusSubPage.SCORES)
                        }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CampusFeatureTile(
                        title = "图书馆",
                        subtitle = if (cache.loans.isNotEmpty()) {
                            "在借 ${cache.loans.size} 本 · 搜书/续借"
                        } else {
                            "免登录搜书 · ISBN扫码"
                        },
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            campusViewModel.navigateTo(CampusSubPage.LIBRARY)
                        }
                    )
                    CampusFeatureTile(
                        title = "空教室查询",
                        subtitle = "默认当前节次 · 查自习室",
                        icon = Icons.Default.MeetingRoom,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (account == null) campusViewModel.openLoginDialog()
                            else campusViewModel.navigateTo(CampusSubPage.CLASSROOMS)
                        }
                    )
                }
            }

            item {
                Text(
                    "进阶教务与联动",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CampusFeatureTile(
                        title = "教学周历",
                        subtitle = if (cache.calendar.weeks.isNotEmpty()) {
                            "共 ${cache.calendar.weeks.size} 周 · 节假日备注"
                        } else {
                            "开学周 · 考试周"
                        },
                        icon = Icons.Default.CalendarMonth,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (account == null) campusViewModel.openLoginDialog()
                            else campusViewModel.navigateTo(CampusSubPage.CALENDAR)
                        }
                    )
                    CampusFeatureTile(
                        title = "培养方案",
                        subtitle = if (cache.trainingPlan.groups.isNotEmpty()) {
                            "${cache.trainingPlan.groups.size} 个课程模块"
                        } else {
                            "修读进度 · 学分清单"
                        },
                        icon = Icons.Default.School,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (account == null) campusViewModel.openLoginDialog()
                            else campusViewModel.navigateTo(CampusSubPage.TRAINING_PLAN)
                        }
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CampusFeatureTile(
                        title = "全校课表",
                        subtitle = "查班级 / 教师 / 课程",
                        icon = Icons.Default.Search,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (account == null) campusViewModel.openLoginDialog()
                            else campusViewModel.navigateTo(CampusSubPage.PUBLIC_SCHEDULE)
                        }
                    )
                    CampusFeatureTile(
                        title = "学生评教",
                        subtitle = "免登录页内直达评教",
                        icon = Icons.Default.RateReview,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (account == null) campusViewModel.openLoginDialog()
                            else campusViewModel.navigateTo(CampusSubPage.EVALUATE)
                        }
                    )
                }
            }

            item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (account == null) campusViewModel.openLoginDialog()
                                else campusViewModel.syncScheduleToSignMonitor(onScheduleSynced)
                            },
                        border = monoCardBorder(),
                        colors = monoCardColors(),
                        elevation = monoCardElevation()
                    ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                Icons.Default.Sync,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    "将教务课表同步至自动签到监控",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (cache.courseTable.cells.isNotEmpty()) {
                                        "一键用官方课表 + 校历覆盖当前签到监控课表"
                                    } else {
                                        "请先拉取教务课表后再执行同步"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (account != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val dowNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
                        val dayLabel = dowNames[today.dayOfWeek.value - 1]
                        Text(
                            text = "今日课程（$dayLabel${currentWeek?.let { " · 第${it}周" }.orEmpty()}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { campusViewModel.navigateTo(CampusSubPage.TIMETABLE) }) {
                            Text("查看周课表")
                        }
                    }
                }

                if (cache.courseTable.cells.isEmpty()) {
                    item {
                        Card {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "尚未缓存教务课表",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilledTonalButton(onClick = { campusViewModel.refreshAll() }) {
                                    Text("立即拉取")
                                }
                            }
                        }
                    }
                } else if (todayCourses.isEmpty()) {
                    item {
                        Card {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "今天没有排课，好好休息或去自习吧",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(todayCourses.size) { index ->
                        TodayCourseCard(cell = todayCourses[index])
                    }
                }
            }
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("解绑统一认证账号") },
            text = { Text("解绑后将清除统一认证密码与会话 Cookie（不影响学习通签到账号），确定继续？") },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutConfirm = false
                    campusViewModel.logoutCampus()
                }) {
                    Text("确定解绑", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun CampusFeatureTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        border = monoCardBorder(),
        colors = monoCardColors(),
        elevation = monoCardElevation()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TodayCourseCard(cell: CampusCourseCell) {
    val isNow = remember(cell.startAt, cell.endAt) {
        isCurrentTimeInRange(cell.startAt, cell.endAt)
    }
    val isMono = LocalIsMonoLineTheme.current
    Card(
        border = monoCardBorder(strong = isNow),
        colors = if (isMono) {
            monoCardColors(emphasized = isNow)
        } else {
            CardDefaults.cardColors(
                containerColor = if (isNow) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
        },
        elevation = monoCardElevation()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.width(68.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = cell.startAt.ifBlank { "第${cell.slotIndex + 1}大节" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (cell.endAt.isNotBlank()) {
                    Text(
                        text = cell.endAt,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = cell.courseName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildList {
                    if (cell.place.isNotBlank()) add(cell.place)
                    if (cell.teacher.isNotBlank()) add(cell.teacher)
                    if (cell.sectionText.isNotBlank()) add("${cell.sectionText}节")
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (isNow) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = "上课中",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

private fun isCurrentTimeInRange(startAt: String, endAt: String): Boolean {
    val nowMin = LocalTime.now().let { it.hour * 60 + it.minute }
    val s = startAt.split(":").takeIf { it.size == 2 }?.let {
        (it[0].toIntOrNull() ?: return false) * 60 + (it[1].toIntOrNull() ?: return false)
    } ?: return false
    val e = endAt.split(":").takeIf { it.size == 2 }?.let {
        (it[0].toIntOrNull() ?: return false) * 60 + (it[1].toIntOrNull() ?: return false)
    } ?: return false
    return nowMin in (s - 15)..(e + 5)
}

@Composable
private fun CampusLoginDialog(
    schoolName: String,
    initialUsercode: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit
) {
    var usercode by remember { mutableStateOf(initialUsercode) }
    var password by remember { mutableStateOf("") }
    var showPwd by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("统一身份认证登录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "$schoolName · 仅保存在本机 Keystore",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = usercode,
                    onValueChange = { usercode = it },
                    label = { Text("学号 / 教职工号") },
                    leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("统一身份认证密码") },
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = { showPwd = !showPwd }) {
                            Icon(
                                if (showPwd) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    singleLine = true,
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(usercode, password) },
                enabled = !isBusy && usercode.isNotBlank() && password.isNotBlank()
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("绑定并登录")
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !isBusy) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun CampusCaptchaDialog(
    pending: PendingCampusCaptcha,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var code by remember(pending.imageBytes) { mutableStateOf("") }
    val bitmap = remember(pending.imageBytes) {
        BitmapFactory.decodeByteArray(pending.imageBytes, 0, pending.imageBytes.size)
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("图形验证码") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    pending.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "图形验证码",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                    )
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("输入图中验证码") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(code) },
                enabled = !isBusy && code.isNotBlank()
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("确认提交")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("取消")
            }
        }
    )
}
