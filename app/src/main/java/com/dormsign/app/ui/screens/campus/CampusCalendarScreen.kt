package com.dormsign.app.ui.screens.campus

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dormsign.app.core.campus.EdusysHtmlParser
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.CampusCalendarWeek
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusCalendarScreen(
    campusViewModel: CampusViewModel,
    appState: AppStateData,
    uiState: CampusUiState
) {
    val calendar = appState.campusCache.calendar
    val todayStr = remember { LocalDate.now().toString() }
    val currentWeek = remember(calendar, todayStr) {
        EdusysHtmlParser.currentWeekNumber(calendar)
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = { campusViewModel.navigateHome() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            title = {
                Column {
                    Text("教学周历", fontWeight = FontWeight.Bold)
                    if (calendar.title.isNotBlank()) {
                        Text(
                            text = calendar.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = { campusViewModel.refreshCalendar(calendar.semester) },
                    enabled = !uiState.isLoadingCalendar
                ) {
                    if (uiState.isLoadingCalendar) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新周历")
                    }
                }
            }
        )
        MonoTopBarDivider()

        val isMono = LocalIsMonoLineTheme.current
        if (calendar.semesterOptions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box {
                    FilterChip(
                        selected = menuExpanded,
                        onClick = { menuExpanded = true },
                        label = { Text(calendar.semester.ifBlank { "选择学期" }) }
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        calendar.semesterOptions.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt.name) },
                                onClick = {
                                    menuExpanded = false
                                    campusViewModel.refreshCalendar(opt.value)
                                }
                            )
                        }
                    }
                }
                if (currentWeek != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        border = if (isMono) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
                        color = if (isMono) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "当前第 $currentWeek / ${calendar.weeks.size} 周",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isMono) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        if (calendar.weeks.isEmpty() && !uiState.isLoadingCalendar) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("暂无教学周历数据", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { campusViewModel.refreshCalendar() }) {
                        Text("点击拉取教学周历")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(calendar.weeks, key = { it.weekNumber }) { week ->
                    CalendarWeekCard(
                        week = week,
                        isCurrentWeek = week.weekNumber == currentWeek,
                        todayStr = todayStr
                    )
                }

                if (calendar.tips.isNotBlank()) {
                    item {
                        Text(
                            text = calendar.tips,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarWeekCard(
    week: CampusCalendarWeek,
    isCurrentWeek: Boolean,
    todayStr: String
) {
    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
    val isMono = LocalIsMonoLineTheme.current
    Card(
        border = monoCardBorder(strong = isCurrentWeek),
        elevation = monoCardElevation(),
        colors = if (isMono) {
            monoCardColors(emphasized = isCurrentWeek)
        } else {
            CardDefaults.cardColors(
                containerColor = if (isCurrentWeek) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = week.title.ifBlank { "第 ${week.weekNumber} 周" } + if (isCurrentWeek) "（本周）" else "",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isCurrentWeek) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                val range = if (week.dates.size >= 7) {
                    "${week.dates.first().substring(5)} ~ ${week.dates.last().substring(5)}"
                } else {
                    ""
                }
                Text(
                    text = range,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                week.dates.take(7).forEachIndexed { idx, date ->
                    val isToday = date == todayStr
                    val dayPart = date.takeLast(2)
                    val cellShape = RoundedCornerShape(if (isMono) 2.dp else 6.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(cellShape)
                            .background(
                                if (isToday) MaterialTheme.colorScheme.primary
                                else if (isMono) MaterialTheme.colorScheme.surface
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            )
                            .then(
                                if (isMono && !isToday) {
                                    Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, cellShape)
                                } else Modifier
                            )
                            .padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = dayNames.getOrElse(idx) { "" },
                            fontSize = 10.sp,
                            color = if (isToday) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = dayPart,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            color = if (isToday) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (week.remark.isNotBlank()) {
                Text(
                    text = "备注：${week.remark}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}
