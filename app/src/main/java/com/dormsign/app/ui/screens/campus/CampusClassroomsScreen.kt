package com.dormsign.app.ui.screens.campus

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dormsign.app.core.campus.EdusysHtmlParser
import com.dormsign.app.data.AppStateData
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusClassroomsScreen(
    campusViewModel: CampusViewModel,
    appState: AppStateData,
    uiState: CampusUiState
) {
    val slots = campusViewModel.schoolConfig.slots
    val today = remember { LocalDate.now() }
    val currentWeek = remember(appState.campusCache.calendar, today) {
        EdusysHtmlParser.currentWeekNumber(appState.campusCache.calendar, today) ?: 1
    }
    val defaultSlot = remember { currentOrNextSlotIndex() }

    var selectedWeek by remember(currentWeek) { mutableIntStateOf(currentWeek) }
    var selectedDay by remember { mutableIntStateOf(today.dayOfWeek.value) }
    var selectedSlot by remember { mutableIntStateOf(defaultSlot) }
    val selectedBuilding = uiState.selectedClassroomBuilding
    var onlyFree by remember { mutableStateOf(true) }

    val options = uiState.classroomOptions

    LaunchedEffect(Unit) {
        campusViewModel.initClassrooms(week = selectedWeek)
    }

    val filteredRooms = remember(uiState.classroomRows, selectedDay, selectedSlot, onlyFree) {
        uiState.classroomRows.mapNotNull { row ->
            val targetSlot = row.slots.firstOrNull {
                it.dayOfWeek == selectedDay && it.slotIndex == selectedSlot
            } ?: return@mapNotNull null
            if (onlyFree && !targetSlot.isFree) return@mapNotNull null
            row to targetSlot
        }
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
                    Text("空教室查询", fontWeight = FontWeight.Bold)
                    Text(
                        "默认定位第${selectedWeek}周 · 周${dayChar(selectedDay)} · ${slots.getOrNull(selectedSlot)?.label.orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        campusViewModel.queryClassrooms(
                            buildingId = selectedBuilding,
                            week = selectedWeek
                        )
                    },
                    enabled = !uiState.isLoadingClassrooms
                ) {
                    if (uiState.isLoadingClassrooms) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "重新查询")
                    }
                }
            }
        )
        MonoTopBarDivider()

        // 教学楼横滑选择
        if (options != null && options.buildings.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedBuilding.isBlank(),
                    onClick = {
                        campusViewModel.queryClassrooms(buildingId = "", week = selectedWeek)
                    },
                    label = { Text("全部教学楼") }
                )
                options.buildings.forEach { b ->
                    FilterChip(
                        selected = selectedBuilding == b.value,
                        onClick = {
                            campusViewModel.queryClassrooms(buildingId = b.value, week = selectedWeek)
                        },
                        label = { Text(b.name) }
                    )
                }
            }
        }

        // 星期与空闲切换
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = onlyFree,
                onClick = { onlyFree = !onlyFree },
                label = { Text(if (onlyFree) "仅看空闲" else "全部教室") }
            )
            for (d in 1..7) {
                FilterChip(
                    selected = selectedDay == d,
                    onClick = { selectedDay = d },
                    label = { Text("周${dayChar(d)}") }
                )
            }
        }

        // 大节选择
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            slots.forEach { slot ->
                FilterChip(
                    selected = selectedSlot == slot.slotIndex,
                    onClick = { selectedSlot = slot.slotIndex },
                    label = { Text("${slot.label}(${slot.startAt})") }
                )
            }
        }

        HorizontalDivider()

        if (uiState.isLoadingClassrooms && uiState.classroomRows.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (filteredRooms.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (uiState.classroomRows.isEmpty()) "请点击右上角或选择教学楼查询" else "该时段暂无符合条件的教室",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { campusViewModel.queryClassrooms(selectedBuilding, selectedWeek) }) {
                        Text("重新加载")
                    }
                }
            }
        } else {
            val isMono = LocalIsMonoLineTheme.current
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        text = "共找到 ${filteredRooms.size} 间${if (onlyFree) "空闲" else ""}教室",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(filteredRooms, key = { "${it.first.classroomCode}_${it.first.classroomName}" }) { (room, slot) ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !slot.isFree) {
                                campusViewModel.inspectClassroomDetail(room, slot, selectedWeek)
                            },
                        border = monoCardBorder(strong = slot.isFree),
                        elevation = monoCardElevation(),
                        colors = monoCardColors()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = room.classroomName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                val sub = buildList {
                                    if (room.capacity.isNotBlank()) add("座位数 ${room.capacity}")
                                    add("${slot.startAt}-${slot.endAt}")
                                    if (!slot.isFree) add("点击查看占用详情")
                                }.joinToString(" · ")
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                border = if (isMono && !slot.isFree) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                                } else null,
                                color = when {
                                    isMono && slot.isFree -> MaterialTheme.colorScheme.primary
                                    isMono -> MaterialTheme.colorScheme.surface
                                    slot.isFree -> Color(0xFFDCFCE7)
                                    else -> Color(0xFFFEE2E2)
                                }
                            ) {
                                Text(
                                    text = if (slot.isFree) "空闲" else slot.content.ifBlank { "占用" },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isMono && slot.isFree -> MaterialTheme.colorScheme.onPrimary
                                        isMono -> MaterialTheme.colorScheme.error
                                        slot.isFree -> Color(0xFF166534)
                                        else -> Color(0xFF991B1B)
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    uiState.inspectedClassroomDetail?.let { detailPairs ->
        AlertDialog(
            onDismissRequest = { campusViewModel.closeClassroomDetail() },
            title = { Text("教室占用详情") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (detailPairs.isEmpty()) {
                        Text("未查询到更详细的占用说明", style = MaterialTheme.typography.bodySmall)
                    } else {
                        detailPairs.forEachIndexed { idx, event ->
                            if (idx > 0) HorizontalDivider()
                            event.forEach { (k, v) ->
                                Text("$k：$v", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { campusViewModel.closeClassroomDetail() }) {
                    Text("关闭")
                }
            }
        )
    }
}

private fun dayChar(day: Int): String = when (day) {
    1 -> "一"
    2 -> "二"
    3 -> "三"
    4 -> "四"
    5 -> "五"
    6 -> "六"
    else -> "日"
}

private fun currentOrNextSlotIndex(): Int {
    val nowMin = LocalTime.now().let { it.hour * 60 + it.minute }
    val endMins = listOf(9 * 60 + 35, 11 * 60 + 30, 14 * 60 + 45, 16 * 60 + 35, 18 * 60 + 25, 21 * 60 + 35)
    val idx = endMins.indexOfFirst { nowMin <= it }
    return if (idx >= 0) idx else 0
}
