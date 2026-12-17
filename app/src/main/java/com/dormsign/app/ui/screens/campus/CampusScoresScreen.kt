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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dormsign.app.core.campus.EdusysHtmlParser
import com.dormsign.app.core.campus.SemesterScoreGroup
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.CampusScoreItem
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CampusScoresScreen(
    campusViewModel: CampusViewModel,
    appState: AppStateData,
    uiState: CampusUiState
) {
    val scoreData = appState.campusCache.scores
    var keyword by remember { mutableStateOf("") }
    var selectedSemester by remember { mutableStateOf("") }
    var collapsedSemesters by remember { mutableStateOf(setOf<String>()) }
    var detailItem by remember { mutableStateOf<CampusScoreItem?>(null) }
    var showAiDialog by remember { mutableStateOf(false) }

    val allSemesters = remember(scoreData.items) {
        scoreData.items.map { it.semester }.filter { it.isNotBlank() }.distinct().sortedDescending()
    }

    val filteredGroups = remember(scoreData.items, keyword, selectedSemester) {
        val q = keyword.trim().lowercase()
        val filtered = scoreData.items.filter { item ->
            val matchSem = selectedSemester.isBlank() || item.semester == selectedSemester
            val matchKw = q.isBlank() ||
                item.courseName.lowercase().contains(q) ||
                item.courseCode.lowercase().contains(q)
            matchSem && matchKw
        }
        EdusysHtmlParser.groupAndComputeScores(filtered)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = { campusViewModel.navigateHome() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            title = { Text("成绩与 GPA", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(
                    onClick = { showAiDialog = true },
                    enabled = scoreData.items.isNotEmpty()
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "本地 AI 成绩分析")
                }
                IconButton(
                    onClick = { campusViewModel.refreshScores() },
                    enabled = !uiState.isLoadingScores
                ) {
                    if (uiState.isLoadingScores) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新成绩")
                    }
                }
            }
        )
        MonoTopBarDivider()

        if (scoreData.items.isEmpty() && !uiState.isLoadingScores) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("暂无成绩缓存", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { campusViewModel.refreshScores() }) {
                        Text("点击查询教务成绩")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val summary = scoreData.summary
                if (summary.officialGpa.isNotBlank() || summary.totalCredits.isNotBlank()) {
                    item {
                        Card(
                            border = monoCardBorder(strong = true),
                            elevation = monoCardElevation(),
                            colors = monoCardColors(emphasized = true)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceAround
                            ) {
                                SummaryMetric("平均绩点", summary.officialGpa.ifBlank { "-" })
                                SummaryMetric("平均成绩", summary.officialAvgScore.ifBlank { "-" })
                                SummaryMetric("总学分", summary.totalCredits.ifBlank { "-" })
                                SummaryMetric("已修门数", summary.courseCount.ifBlank { "${scoreData.items.size}" })
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        placeholder = { Text("搜索课程名称或编号") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (allSemesters.size > 1) {
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = selectedSemester.isBlank(),
                                onClick = { selectedSemester = "" },
                                label = { Text("全部学期") }
                            )
                            allSemesters.forEach { sem ->
                                FilterChip(
                                    selected = selectedSemester == sem,
                                    onClick = { selectedSemester = sem },
                                    label = { Text(sem) }
                                )
                            }
                        }
                    }
                }

                items(filteredGroups, key = { it.semester }) { group ->
                    val collapsed = group.semester in collapsedSemesters
                    SemesterScoreCard(
                        group = group,
                        collapsed = collapsed,
                        onToggleCollapse = {
                            collapsedSemesters = if (collapsed) {
                                collapsedSemesters - group.semester
                            } else {
                                collapsedSemesters + group.semester
                            }
                        },
                        onClickItem = { detailItem = it }
                    )
                }

                item {
                    Text(
                        text = "提示：学期算术均分与学分加权均分由客户端按 60 分及以上数字成绩精确估算，正式绩点请以教务汇总为准。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    detailItem?.let { item ->
        AlertDialog(
            onDismissRequest = { detailItem = null },
            title = { Text(item.courseName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("开课学期：${item.semester}", style = MaterialTheme.typography.bodySmall)
                    Text("课程编号：${item.courseCode}", style = MaterialTheme.typography.bodySmall)
                    Text("最终成绩：${item.score}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    if (item.gradePoint.isNotBlank()) Text("课程绩点：${item.gradePoint}", style = MaterialTheme.typography.bodySmall)
                    Text("学分 / 学时：${item.credit} 学分 / ${item.period} 学时", style = MaterialTheme.typography.bodySmall)
                    if (item.courseNature.isNotBlank()) Text("课程性质：${item.courseNature}", style = MaterialTheme.typography.bodySmall)
                    if (item.courseType.isNotBlank()) Text("课程属性：${item.courseType}", style = MaterialTheme.typography.bodySmall)
                    if (item.examNature.isNotBlank()) Text("考试性质：${item.examNature}", style = MaterialTheme.typography.bodySmall)
                    if (item.accessMethod.isNotBlank()) Text("考核方式：${item.accessMethod}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailItem = null }) {
                    Text("关闭")
                }
            }
        )
    }

    if (showAiDialog) {
        val aiCfg = appState.campusCache.aiConfig
        var baseUrl by remember(aiCfg.baseUrl) { mutableStateOf(aiCfg.baseUrl) }
        var model by remember(aiCfg.model) { mutableStateOf(aiCfg.model) }
        var apiKeyInput by remember { mutableStateOf("") }
        var showConfig by remember { mutableStateOf(!aiCfg.isConfigured) }

        AlertDialog(
            onDismissRequest = { if (!uiState.isAnalyzingScores) showAiDialog = false },
            title = { Text("AI 成绩分析（直连自定义 API）") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (aiCfg.isConfigured) "已配置：${aiCfg.model}" else "尚未配置 API Key",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(onClick = { showConfig = !showConfig }) {
                            Text(if (showConfig) "收起配置" else "修改 API")
                        }
                    }

                    if (showConfig) {
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("Base URL (OpenAI 兼容)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = model,
                            onValueChange = { model = it },
                            label = { Text("模型名称 (如 deepseek-chat / gpt-4o-mini)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text(if (aiCfg.isConfigured) "新 API Key（留空保持不变）" else "API Key（Keystore 加密存储）") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = {
                                campusViewModel.saveAiConfig(baseUrl, model, apiKeyInput)
                                apiKeyInput = ""
                                showConfig = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("保存 API 配置")
                        }
                    }

                    HorizontalDivider()
                    if (uiState.isAnalyzingScores) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    } else if (appState.campusCache.lastAiScoreReport.isNotBlank()) {
                        Text(
                            text = appState.campusCache.lastAiScoreReport,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text(
                            "点击下方按钮，将本机缓存的成绩单直发至您配置的大模型接口生成学业分析报告。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (apiKeyInput.isNotBlank()) {
                            campusViewModel.saveAiConfig(baseUrl, model, apiKeyInput)
                            apiKeyInput = ""
                        }
                        campusViewModel.runAiScoreAnalysis()
                    },
                    enabled = !uiState.isAnalyzingScores && (aiCfg.isConfigured || apiKeyInput.isNotBlank())
                ) {
                    Text(if (appState.campusCache.lastAiScoreReport.isNotBlank()) "重新分析" else "开始分析")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAiDialog = false }, enabled = !uiState.isAnalyzingScores) {
                    Text("关闭")
                }
            }
        )
    }
}

@Composable
private fun SummaryMetric(label: String, value: String) {
    val isMono = LocalIsMonoLineTheme.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (isMono) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isMono) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
        )
    }
}

@Composable
private fun SemesterScoreCard(
    group: SemesterScoreGroup,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onClickItem: (CampusScoreItem) -> Unit
) {
    Card(
        border = monoCardBorder(),
        elevation = monoCardElevation(),
        colors = monoCardColors()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleCollapse)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${group.semester} 学期（${group.items.size} 门）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    val avgStr = group.arithmeticAvg?.let { String.format(Locale.US, "%.2f", it) } ?: "-"
                    val weightedStr = group.weightedAvg?.let { String.format(Locale.US, "%.2f", it) } ?: "-"
                    Text(
                        text = "加权 $weightedStr · 均分 $avgStr · ${String.format(Locale.US, "%.1f", group.totalCredits)} 学分",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (collapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                    contentDescription = null
                )
            }

            if (!collapsed) {
                group.items.forEach { item ->
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onClickItem(item) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.courseName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = buildList {
                                if (item.courseType.isNotBlank()) add(item.courseType)
                                if (item.credit.isNotBlank()) add("${item.credit}学分")
                                if (item.gradePoint.isNotBlank()) add("绩点 ${item.gradePoint}")
                            }.joinToString(" · ")
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val scoreVal = item.numericScore
                        val scoreColor = when {
                            item.needsEvaluation || (scoreVal != null && scoreVal < 60.0) -> MaterialTheme.colorScheme.error
                            scoreVal != null && scoreVal >= 90.0 -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Text(
                            text = item.score.ifBlank { "-" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = scoreColor,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                }
            }
        }
    }
}
