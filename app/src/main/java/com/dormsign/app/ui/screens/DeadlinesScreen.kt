package com.dormsign.app.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dormsign.app.core.protocol.CalendarExporter
import com.dormsign.app.core.protocol.DeadlineApi
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.DeadlineItem
import com.dormsign.app.data.DeadlineType
import com.dormsign.app.ui.MainUiState
import com.dormsign.app.ui.MainViewModel
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation

private enum class DeadlineFilter(val label: String) {
    PENDING("待办未完成"),
    WORK("作业"),
    EXAM("考试"),
    QUIZ("随堂测验"),
    BOOK_DUE("还书"),
    ALL("全部")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeadlinesScreen(
    viewModel: MainViewModel,
    appState: AppStateData,
    uiState: MainUiState
) {
    val context = LocalContext.current
    val activePhone = uiState.deadlineAccountPhone.ifBlank { appState.primaryAccount?.phone.orEmpty() }
    var filter by remember { mutableStateOf(DeadlineFilter.PENDING) }

    LaunchedEffect(activePhone) {
        if (activePhone.isNotBlank() && appState.deadlines.none { it.accountPhone == activePhone } && !uiState.isSyncingDeadlines) {
            viewModel.syncDeadlines(activePhone)
        }
    }

    val filteredItems = remember(appState.deadlines, activePhone, filter) {
        val byAcc = appState.deadlines.filter { it.accountPhone == activePhone || it.accountPhone.isBlank() }
        when (filter) {
            DeadlineFilter.PENDING -> byAcc.filter { !it.isCompleted && !it.isIgnored }
            DeadlineFilter.WORK -> byAcc.filter { it.type == DeadlineType.WORK }
            DeadlineFilter.EXAM -> byAcc.filter { it.type == DeadlineType.EXAM }
            DeadlineFilter.QUIZ -> byAcc.filter { it.type == DeadlineType.QUIZ }
            DeadlineFilter.BOOK_DUE -> byAcc.filter { it.type == DeadlineType.BOOK_DUE }
            DeadlineFilter.ALL -> byAcc
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("作业与考试 DDL", fontWeight = FontWeight.Bold)
                    val syncTip = if (appState.lastDeadlineSyncTime > 0L) {
                        "上次同步: ${DeadlineApi.formatTimestamp(appState.lastDeadlineSyncTime)}"
                    } else {
                        "尚未同步，点击右上角刷新"
                    }
                    Text(
                        syncTip,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = { viewModel.syncDeadlines(activePhone) },
                    enabled = !uiState.isSyncingDeadlines
                ) {
                    if (uiState.isSyncingDeadlines) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "同步作业和考试")
                    }
                }
            }
        )
        MonoTopBarDivider()

        if (appState.accounts.size > 1) {
            FlowRow(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                appState.accounts.forEach { acc ->
                    FilterChip(
                        selected = acc.phone == activePhone,
                        onClick = { viewModel.selectDeadlineAccount(acc.phone) },
                        label = { Text(acc.name.ifBlank { acc.phone }) }
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DeadlineFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) }
                )
            }
        }

        if (uiState.deadlineDebugSummary.isNotBlank()) {
            Text(
                text = uiState.deadlineDebugSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }

        if (filteredItems.isEmpty() && !uiState.isSyncingDeadlines) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.DoneAll,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("当前筛选下暂无待办作业或考试", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { viewModel.syncDeadlines(activePhone) }) {
                        Text("立即刷新抓取")
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredItems, key = { it.id }) { item ->
                    DeadlineCard(
                        item = item,
                        onAddCalendar = { CalendarExporter.openInsertCalendarEvent(context, item) },
                        onToggleIgnore = { viewModel.toggleIgnoreDeadline(item.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DeadlineCard(
    item: DeadlineItem,
    onAddCalendar: () -> Unit,
    onToggleIgnore: () -> Unit
) {
    val now = System.currentTimeMillis()
    val remainMs = item.deadlineMillis?.let { it - now }
    val (badgeText, badgeColor) = when {
        item.isIgnored -> "已忽略" to Color.Gray
        item.isCompleted -> "已完成" to Color(0xFF16A34A)
        remainMs == null -> item.statusText.ifBlank { "待查看" } to Color(0xFF2563EB)
        remainMs <= 0L -> "已截止" to Color(0xFF6B7280)
        remainMs < 24 * 3_600_000L -> {
            val h = (remainMs / 3_600_000L)
            val m = (remainMs % 3_600_000L) / 60_000L
            (if (h > 0) "剩 ${h}h ${m}m" else "剩 ${m.coerceAtLeast(1)} 分钟") to Color(0xFFDC2626)
        }
        remainMs < 72 * 3_600_000L -> "剩 ${remainMs / 86_400_000L} 天" to Color(0xFFEA580C)
        else -> "剩 ${remainMs / 86_400_000L} 天" to Color(0xFF2563EB)
    }

    val typeLabel = when (item.type) {
        DeadlineType.WORK -> "作业"
        DeadlineType.EXAM -> "考试"
        DeadlineType.QUIZ -> "测验"
        DeadlineType.BOOK_DUE -> "还书"
    }

    val isMono = LocalIsMonoLineTheme.current
    val isUrgent = !item.isCompleted && !item.isIgnored && remainMs != null && remainMs in 1L..(24 * 3_600_000L)
    Card(
        modifier = Modifier.fillMaxWidth(),
        border = if (isMono && isUrgent) {
            androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
        } else {
            monoCardBorder(strong = isUrgent)
        },
        colors = if (isMono) {
            monoCardColors()
        } else {
            CardDefaults.cardColors(
                containerColor = if (isUrgent) {
                    Color(0xFFFEF2F2)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
        },
        elevation = if (isMono) monoCardElevation() else CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Surface(
                    color = badgeColor.copy(alpha = 0.14f),
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(item.courseName)
                    if (item.deadlineText.isNotBlank()) append(" · 截止 ${item.deadlineText}")
                    if (item.statusText.isNotBlank()) append(" · ${item.statusText}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onAddCalendar) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("加入日历")
                }
                TextButton(onClick = onToggleIgnore) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (item.isIgnored) "取消忽略" else "标记忽略")
                }
            }
        }
    }
}
