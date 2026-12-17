package com.dormsign.app.ui.screens.campus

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.TrainingPlanGroup
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CampusTrainingPlanScreen(
    campusViewModel: CampusViewModel,
    appState: AppStateData,
    uiState: CampusUiState
) {
    val plan = appState.campusCache.trainingPlan
    // 0: 全部, 1: 未修/未通过, 2: 已修通过
    var statusFilter by remember { mutableIntStateOf(0) }
    var expandedGroups by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(Unit) {
        if (plan.groups.isEmpty() && !uiState.isLoadingTrainingPlan) {
            campusViewModel.refreshTrainingPlan()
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
                    Text("培养方案", fontWeight = FontWeight.Bold)
                    if (plan.title.isNotBlank()) {
                        Text(
                            plan.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = { campusViewModel.refreshTrainingPlan() },
                    enabled = !uiState.isLoadingTrainingPlan
                ) {
                    if (uiState.isLoadingTrainingPlan) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新培养方案")
                    }
                }
            }
        )
        MonoTopBarDivider()

        val isMono = LocalIsMonoLineTheme.current
        if (plan.groups.isEmpty() && !uiState.isLoadingTrainingPlan) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("暂无培养方案缓存", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { campusViewModel.refreshTrainingPlan() }) {
                        Text("从教务系统拉取")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (plan.cultivateTarget.isNotBlank()) {
                    item {
                        Card(
                            border = monoCardBorder(strong = true),
                            elevation = monoCardElevation(),
                            colors = if (isMono) {
                                monoCardColors(emphasized = true)
                            } else {
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                                )
                            }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    "培养目标",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    plan.cultivateTarget,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("全部课程", "未修 / 不及格", "已修通过").forEachIndexed { idx, label ->
                            FilterChip(
                                selected = statusFilter == idx,
                                onClick = { statusFilter = idx },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                items(plan.groups, key = { it.title }) { group ->
                    TrainingPlanGroupCard(
                        group = group,
                        statusFilter = statusFilter,
                        expanded = group.title in expandedGroups,
                        onToggle = {
                            expandedGroups = if (group.title in expandedGroups) {
                                expandedGroups - group.title
                            } else {
                                expandedGroups + group.title
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TrainingPlanGroupCard(
    group: TrainingPlanGroup,
    statusFilter: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val due = group.dueCredits.toFloatOrNull() ?: 0f
    val earned = group.earnedCredits.toFloatOrNull() ?: 0f
    val progress = if (due > 0f) (earned / due).coerceIn(0f, 1f) else 0f

    val filteredCourses = remember(group.courses, statusFilter) {
        when (statusFilter) {
            1 -> group.courses.filter { !it.status.contains("通过") && !it.status.contains("及格") || it.status.contains("不及格") }
            2 -> group.courses.filter { (it.status.contains("通过") || it.status.contains("已修")) && !it.status.contains("不及格") }
            else -> group.courses
        }
    }

    val isMono = LocalIsMonoLineTheme.current
    Card(
        border = monoCardBorder(),
        elevation = monoCardElevation(),
        colors = monoCardColors()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = group.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "已修 ${group.earnedCredits.ifBlank { "-" }} / 应修 ${group.dueCredits.ifBlank { "-" }}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null
                    )
                }
                if (due > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (expanded) {
                if (filteredCourses.isEmpty()) {
                    HorizontalDivider()
                    Text(
                        "当前筛选下无课程",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                } else {
                    filteredCourses.forEach { course ->
                        HorizontalDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = course.courseName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                val sub = buildList {
                                    if (course.credit.isNotBlank()) add("${course.credit}学分")
                                    if (course.courseType.isNotBlank()) add(course.courseType)
                                    if (course.term.isNotBlank()) add("第${course.term}学期")
                                }.joinToString(" · ")
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val statusText = when {
                                course.status.isBlank() -> "未修"
                                course.score.isNotBlank() -> "${course.status}(${course.score})"
                                else -> course.status
                            }
                            val statusColor = when {
                                course.status.contains("不及格") -> MaterialTheme.colorScheme.error
                                course.status.isBlank() -> MaterialTheme.colorScheme.onSurfaceVariant
                                isMono -> MaterialTheme.colorScheme.primary
                                else -> Color(0xFF16A34A)
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor
                            )
                        }
                    }
                }
            }
        }
    }
}
