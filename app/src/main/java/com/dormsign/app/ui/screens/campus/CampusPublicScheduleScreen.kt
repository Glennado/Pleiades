package com.dormsign.app.ui.screens.campus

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusPublicScheduleScreen(
    campusViewModel: CampusViewModel,
    uiState: CampusUiState
) {
    val modes = listOf("class" to "班级课表", "teacher" to "教师课表", "lesson" to "课程课表")
    var selectedTab by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    val currentMode = modes[selectedTab].first
    val placeholder = when (currentMode) {
        "teacher" -> "输入教师姓名（如：张伟）"
        "lesson" -> "输入课程名称（如：高等数学）"
        else -> "输入班级名称（如：计科2301）"
    }

    val dayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = { campusViewModel.navigateHome() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            title = { Text("全校课表查询", fontWeight = FontWeight.Bold) }
        )
        MonoTopBarDivider()

        TabRow(selectedTabIndex = selectedTab) {
            modes.forEachIndexed { idx, (_, label) ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label) }
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                placeholder = { Text(placeholder) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (keyword.isNotBlank()) campusViewModel.queryPublicSchedule(currentMode, keyword)
                    }
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { campusViewModel.queryPublicSchedule(currentMode, keyword) },
                enabled = keyword.isNotBlank() && !uiState.isLoadingPublicSchedule
            ) {
                Text("查询")
            }
        }

        if (uiState.isLoadingPublicSchedule) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (uiState.publicScheduleEntries.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "输入班级、教师或课程关键字查询全校排课（蹭课/找老师必备）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            val sorted = remember(uiState.publicScheduleEntries) {
                uiState.publicScheduleEntries.sortedWith(compareBy({ it.dayOfWeek }, { it.slotIndex }, { it.ownerTitle }))
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        "共查询到 ${sorted.size} 条排课记录",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(sorted) { entry ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        border = monoCardBorder(),
                        elevation = monoCardElevation(),
                        colors = monoCardColors()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = entry.courseName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${dayNames.getOrElse(entry.dayOfWeek - 1) { "" }} ${entry.startAt}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            val meta = buildList {
                                if (entry.ownerTitle.isNotBlank() && entry.ownerTitle != entry.courseName) add(entry.ownerTitle)
                                if (entry.teacher.isNotBlank() && entry.teacher != entry.ownerTitle) add(entry.teacher)
                                if (entry.className.isNotBlank() && entry.className != entry.ownerTitle) add(entry.className)
                            }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val loc = buildList {
                                if (entry.place.isNotBlank()) add(entry.place)
                                if (entry.weeksText.isNotBlank()) add(entry.weeksText)
                            }.joinToString(" · ")
                            if (loc.isNotBlank()) {
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    text = loc,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
