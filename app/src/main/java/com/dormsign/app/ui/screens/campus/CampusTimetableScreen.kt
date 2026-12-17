package com.dormsign.app.ui.screens.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dormsign.app.core.campus.EdusysHtmlParser
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.CampusCourseCell
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import java.time.LocalDate
import kotlin.math.abs

private val CourseCardPalette = listOf(
    Color(0xFFDBEAFE) to Color(0xFF1E3A8A),
    Color(0xFFCCFBF1) to Color(0xFF115E59),
    Color(0xFFFEF3C7) to Color(0xFF92400E),
    Color(0xFFFCE7F3) to Color(0xFF9D174D),
    Color(0xFFE0E7FF) to Color(0xFF3730A3),
    Color(0xFFDCFCE7) to Color(0xFF166534),
    Color(0xFFF3E8FF) to Color(0xFF6B21A8),
    Color(0xFFFFEDD5) to Color(0xFF9A3412)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusTimetableScreen(
    campusViewModel: CampusViewModel,
    appState: AppStateData,
    uiState: CampusUiState,
    onScheduleSynced: () -> Unit
) {
    val tableData = appState.campusCache.courseTable
    val calendarData = appState.campusCache.calendar
    val slots = campusViewModel.schoolConfig.slots
    val isMono = LocalIsMonoLineTheme.current
    val today = remember { LocalDate.now() }
    val currentWeek = remember(calendarData, today) {
        EdusysHtmlParser.currentWeekNumber(calendarData, today)
    }
    val maxWeek = remember(calendarData, tableData) {
        maxOf(
            calendarData.weeks.size,
            tableData.cells.flatMap { it.weeks }.maxOrNull() ?: 20,
            18
        )
    }

    // null 表示整学期，1..maxWeek 表示按周过滤
    var selectedWeek by remember(currentWeek) { mutableStateOf(currentWeek) }
    var semesterMenuExpanded by remember { mutableStateOf(false) }
    var inspectedCells by remember { mutableStateOf<List<CampusCourseCell>>(emptyList()) }

    val visibleCells = remember(tableData.cells, selectedWeek) {
        val w = selectedWeek
        if (w == null) {
            tableData.cells
        } else {
            tableData.cells.filter { it.weeks.isEmpty() || w in it.weeks }
        }
    }

    val cellMap = remember(visibleCells) {
        visibleCells.groupBy { it.dayOfWeek to it.slotIndex }
    }

    val weekDates = remember(calendarData, selectedWeek) {
        val w = selectedWeek ?: return@remember emptyList()
        calendarData.weeks.firstOrNull { it.weekNumber == w }?.dates.orEmpty()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = { campusViewModel.navigateHome() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            title = {
                Column {
                    Text("我的课表", fontWeight = FontWeight.Bold)
                    Text(
                        text = tableData.semester.ifBlank { "当前学期" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = { campusViewModel.syncScheduleToSignMonitor(onScheduleSynced) },
                    enabled = tableData.cells.isNotEmpty()
                ) {
                    Icon(Icons.Default.Sync, contentDescription = "同步至自动签到")
                }
                IconButton(
                    onClick = { campusViewModel.refreshTimetable(tableData.semester) },
                    enabled = !uiState.isLoadingTimetable
                ) {
                    if (uiState.isLoadingTimetable) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新课表")
                    }
                }
            }
        )
        MonoTopBarDivider()

        // 顶部学期 + 周次控制栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box {
                FilterChip(
                    selected = semesterMenuExpanded,
                    onClick = {
                        if (tableData.semesterOptions.isNotEmpty()) {
                            semesterMenuExpanded = true
                        }
                    },
                    label = { Text(tableData.semester.ifBlank { "学期" }, maxLines = 1) }
                )
                DropdownMenu(
                    expanded = semesterMenuExpanded,
                    onDismissRequest = { semesterMenuExpanded = false }
                ) {
                    tableData.semesterOptions.forEach { opt ->
                        DropdownMenuItem(
                            text = { Text(opt.name) },
                            onClick = {
                                semesterMenuExpanded = false
                                campusViewModel.refreshTimetable(semester = opt.value)
                            }
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        val cur = selectedWeek ?: 1
                        selectedWeek = (cur - 1).coerceAtLeast(1)
                    },
                    enabled = (selectedWeek ?: 1) > 1
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一周")
                }

                FilterChip(
                    selected = selectedWeek != null,
                    onClick = {
                        selectedWeek = if (selectedWeek == null) (currentWeek ?: 1) else null
                    },
                    label = {
                        val label = when {
                            selectedWeek == null -> "整学期"
                            selectedWeek == currentWeek -> "第${selectedWeek}周(本周)"
                            else -> "第${selectedWeek}周"
                        }
                        Text(label, maxLines = 1)
                    }
                )

                IconButton(
                    onClick = {
                        val cur = selectedWeek ?: 0
                        selectedWeek = (cur + 1).coerceAtMost(maxWeek)
                    },
                    enabled = (selectedWeek ?: 0) < maxWeek
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一周")
                }
            }
        }

        // 星期表头
        val dayLabels = listOf("一", "二", "三", "四", "五", "六", "日")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                .padding(vertical = 6.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "节次",
                modifier = Modifier.width(42.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            dayLabels.forEachIndexed { idx, label ->
                val dow = idx + 1
                val dateStr = weekDates.getOrNull(idx).orEmpty()
                val shortDate = if (dateStr.length >= 10) dateStr.substring(5) else ""
                val isToday = (selectedWeek == currentWeek || selectedWeek == null) && today.dayOfWeek.value == dow
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "周$label",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    if (shortDate.isNotBlank()) {
                        Text(
                            text = shortDate,
                            fontSize = 10.sp,
                            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        HorizontalDivider()

        if (tableData.cells.isEmpty() && !uiState.isLoadingTimetable) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("暂无课表数据", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { campusViewModel.refreshTimetable() }) {
                        Text("点击从教务系统拉取")
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                slots.forEach { slot ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(94.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        // 左侧节次时间
                        Column(
                            modifier = Modifier
                                .width(42.dp)
                                .fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = slot.label.replace("节", ""),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = slot.startAt,
                                fontSize = 9.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = slot.endAt,
                                fontSize = 9.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // 7 天网格
                        for (dow in 1..7) {
                            val items = cellMap[dow to slot.slotIndex].orEmpty()
                            val first = items.firstOrNull()
                            if (first == null) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(if (isMono) 2.dp else 6.dp))
                                        .background(
                                            if (isMono) MaterialTheme.colorScheme.surface
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                                        )
                                        .then(
                                            if (isMono) Modifier.border(
                                                0.5.dp,
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                                RoundedCornerShape(2.dp)
                                            ) else Modifier
                                        )
                                )
                            } else if (isMono) {
                                val hashBucket = abs(first.courseName.hashCode()) % 4
                                val stripeAlpha = listOf(1.0f, 0.72f, 0.45f, 0.28f)[hashBucket]
                                val cellShape = RoundedCornerShape(2.dp)
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clip(cellShape)
                                        .background(
                                            if (hashBucket == 0) MaterialTheme.colorScheme.surfaceVariant
                                            else MaterialTheme.colorScheme.surface
                                        )
                                        .border(1.dp, MaterialTheme.colorScheme.outline, cellShape)
                                        .clickable { inspectedCells = items }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .fillMaxHeight()
                                            .background(MaterialTheme.colorScheme.outline.copy(alpha = stripeAlpha))
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxSize()
                                            .padding(horizontal = 3.dp, vertical = 4.dp),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = first.courseName,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Column {
                                            if (first.place.isNotBlank()) {
                                                Text(
                                                    text = first.place,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    fontSize = 9.sp,
                                                    lineHeight = 10.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (items.size > 1) {
                                                Text(
                                                    text = "+${items.size - 1}",
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                val (bg, fg) = CourseCardPalette[abs(first.courseName.hashCode()) % CourseCardPalette.size]
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(bg)
                                        .clickable { inspectedCells = items }
                                        .padding(4.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = first.courseName,
                                        color = fg,
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Column {
                                        if (first.place.isNotBlank()) {
                                            Text(
                                                text = "@${first.place}",
                                                color = fg.copy(alpha = 0.85f),
                                                fontSize = 9.sp,
                                                lineHeight = 10.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (items.size > 1) {
                                            Text(
                                                text = "+${items.size - 1}门",
                                                color = fg,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (tableData.tips.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "教务备注：${tableData.tips}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }

    if (inspectedCells.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { inspectedCells = emptyList() },
            title = { Text(if (inspectedCells.size == 1) inspectedCells.first().courseName else "该节次包含 ${inspectedCells.size} 门课") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    inspectedCells.forEachIndexed { idx, cell ->
                        if (idx > 0) HorizontalDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (inspectedCells.size > 1) {
                                Text(cell.courseName, fontWeight = FontWeight.Bold)
                            }
                            if (cell.teacher.isNotBlank()) Text("授课教师：${cell.teacher}", style = MaterialTheme.typography.bodySmall)
                            if (cell.place.isNotBlank()) Text("上课教室：${cell.place}", style = MaterialTheme.typography.bodySmall)
                            if (cell.weeksText.isNotBlank()) Text("上课周次：${cell.weeksText}", style = MaterialTheme.typography.bodySmall)
                            Text("上课时间：${cell.startAt} - ${cell.endAt}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedCells = emptyList() }) {
                    Text("关闭")
                }
            }
        )
    }
}
