package com.dormsign.app.ui.screens.campus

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dormsign.app.data.AppStateData
import com.dormsign.app.data.LibraryBookSummary
import com.dormsign.app.data.LibraryLoanItem
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.components.QrScannerDialog
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CampusLibraryScreen(
    campusViewModel: CampusViewModel,
    appState: AppStateData,
    uiState: CampusUiState
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    var searchField by remember { mutableStateOf("keyWord") }
    var onlyOnShelf by remember { mutableStateOf(false) }
    var showIsbnScanner by remember { mutableStateOf(false) }

    val hasAccount = appState.campusAccount != null

    LaunchedEffect(Unit) {
        campusViewModel.ensureLibraryDiscoverLoaded()
    }

    LaunchedEffect(selectedTab, hasAccount) {
        if (selectedTab == 1 && hasAccount && appState.campusCache.loans.isEmpty()) {
            campusViewModel.refreshLibraryLoans()
        } else if (selectedTab == 2 && hasAccount && uiState.libraryHistory.isEmpty()) {
            campusViewModel.refreshLibraryHistory()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = { campusViewModel.navigateHome() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            title = { Text("图书馆", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = { showIsbnScanner = true }) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = "扫 ISBN 查馆藏")
                }
                if (selectedTab == 1 || selectedTab == 2) {
                    IconButton(
                        onClick = {
                            if (selectedTab == 1) campusViewModel.refreshLibraryLoans()
                            else campusViewModel.refreshLibraryHistory()
                        },
                        enabled = !uiState.isLoadingLibrary
                    ) {
                        if (uiState.isLoadingLibrary) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新借阅")
                        }
                    }
                }
            }
        )
        MonoTopBarDivider()

        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("馆藏检索") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("当前借阅") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("借阅历史") })
        }

        when (selectedTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = keyword,
                                onValueChange = { keyword = it },
                                placeholder = { Text("书名 / 作者 / ISBN") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        if (keyword.isNotBlank()) {
                                            campusViewModel.searchLibraryBooks(keyword, searchField, onlyOnShelf)
                                        }
                                    }
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { campusViewModel.searchLibraryBooks(keyword, searchField, onlyOnShelf) },
                                enabled = keyword.isNotBlank() && !uiState.isLoadingLibrary
                            ) {
                                Text("搜索")
                            }
                        }
                    }

                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("keyWord" to "关键词", "title" to "题名", "author" to "作者", "isbn" to "ISBN").forEach { (field, label) ->
                                FilterChip(
                                    selected = searchField == field,
                                    onClick = { searchField = field },
                                    label = { Text(label) }
                                )
                            }
                            FilterChip(
                                selected = onlyOnShelf,
                                onClick = { onlyOnShelf = !onlyOnShelf },
                                label = { Text("仅看在馆") }
                            )
                        }
                    }

                    if (uiState.libraryHotKeywords.isNotEmpty() && uiState.librarySearchResults.isEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "热门搜索",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    uiState.libraryHotKeywords.forEach { kw ->
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                keyword = kw
                                                searchField = "keyWord"
                                                campusViewModel.searchLibraryBooks(kw, "keyWord", onlyOnShelf)
                                            },
                                            label = { Text(kw) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.isLoadingLibrary) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }

                    if (uiState.librarySearchQuery.isNotBlank()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "检索「${uiState.librarySearchQuery}」共 ${uiState.librarySearchTotal} 条",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                TextButton(onClick = { campusViewModel.clearLibrarySearch() }) {
                                    Text("返回推荐")
                                }
                            }
                        }
                        if (uiState.librarySearchResults.isEmpty() && !uiState.isLoadingLibrary) {
                            item {
                                Text(
                                    "未检索到匹配馆藏图书",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            items(uiState.librarySearchResults, key = { "${it.recordId}_${it.title}" }) { book ->
                                LibraryBookCard(book = book) {
                                    campusViewModel.openLibraryBookDetail(book.recordId)
                                }
                            }
                        }
                    } else {
                        if (uiState.libraryHotBooks.isNotEmpty()) {
                            item {
                                Text(
                                    "近期热门借阅",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(uiState.libraryHotBooks, key = { "hot_${it.recordId}" }) { book ->
                                LibraryBookCard(book = book) {
                                    campusViewModel.openLibraryBookDetail(book.recordId)
                                }
                            }
                        }
                        if (uiState.libraryNewBooks.isNotEmpty()) {
                            item {
                                Text(
                                    "新书通报",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(uiState.libraryNewBooks, key = { "new_${it.recordId}" }) { book ->
                                LibraryBookCard(book = book) {
                                    campusViewModel.openLibraryBookDetail(book.recordId)
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                if (!hasAccount) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("查看当前借阅与一键续借需绑定统一认证")
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { campusViewModel.openLoginDialog() }) {
                                Text("绑定统一认证")
                            }
                        }
                    }
                } else {
                    val loans = appState.campusCache.loans
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val quotaTip = uiState.libraryRemainingQuota?.let { " · 剩余可借 $it 本" }.orEmpty()
                                Text(
                                    "当前在借 ${loans.size} 本$quotaTip",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { campusViewModel.syncLoansToDeadlines() },
                                        enabled = loans.isNotEmpty()
                                    ) {
                                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("同步DDL")
                                    }
                                    if (loans.any { it.loanId.isNotBlank() }) {
                                        FilledTonalButton(
                                            onClick = {
                                                campusViewModel.renewLibraryBooks(loans.mapNotNull { it.loanId.takeIf { id -> id.isNotBlank() } })
                                            },
                                            enabled = !uiState.isLoadingLibrary
                                        ) {
                                            Text("全部续借")
                                        }
                                    }
                                }
                            }
                        }

                        if (loans.isEmpty() && !uiState.isLoadingLibrary) {
                            item {
                                Card(
                                    border = monoCardBorder(),
                                    elevation = monoCardElevation(),
                                    colors = monoCardColors()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("当前没有在借图书", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            items(loans, key = { "${it.loanId}_${it.barcode}_${it.title}" }) { loan ->
                                LibraryLoanCard(
                                    loan = loan,
                                    isHistory = false,
                                    isBusy = uiState.isLoadingLibrary,
                                    onOpenDetail = {
                                        if (loan.recordId.isNotBlank()) campusViewModel.openLibraryBookDetail(loan.recordId)
                                    },
                                    onRenew = {
                                        if (loan.loanId.isNotBlank()) campusViewModel.renewLibraryBooks(listOf(loan.loanId))
                                    }
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                if (!hasAccount) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Button(onClick = { campusViewModel.openLoginDialog() }) {
                            Text("绑定统一认证查看借阅历史")
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (uiState.libraryHistory.isEmpty() && !uiState.isLoadingLibrary) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("暂无借阅历史记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            items(uiState.libraryHistory, key = { "${it.recordId}_${it.loanDate}_${it.title}" }) { loan ->
                                LibraryLoanCard(
                                    loan = loan,
                                    isHistory = true,
                                    isBusy = false,
                                    onOpenDetail = {
                                        if (loan.recordId.isNotBlank()) campusViewModel.openLibraryBookDetail(loan.recordId)
                                    },
                                    onRenew = {}
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showIsbnScanner) {
        QrScannerDialog(
            title = "扫描图书背面 ISBN 条形码",
            continuous = false,
            onScanned = { raw ->
                val cleaned = raw.replace(Regex("[^0-9Xx]"), "")
                if (cleaned.length == 10 || cleaned.length == 13) {
                    keyword = cleaned
                    searchField = "isbn"
                    selectedTab = 0
                    campusViewModel.searchLibraryBooks(cleaned, "isbn", onlyOnShelf)
                } else {
                    keyword = raw.trim()
                    searchField = "keyWord"
                    selectedTab = 0
                    campusViewModel.searchLibraryBooks(raw.trim(), "keyWord", onlyOnShelf)
                }
            },
            onDismiss = { showIsbnScanner = false }
        )
    }

    if (uiState.isLoadingBookDetail || uiState.inspectedBookDetail != null) {
        val detail = uiState.inspectedBookDetail
        AlertDialog(
            onDismissRequest = { campusViewModel.closeLibraryBookDetail() },
            title = { Text(detail?.title ?: "加载馆藏信息...") },
            text = {
                if (uiState.isLoadingBookDetail && detail == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (detail != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "馆藏与架位（共 ${detail.totalCollections} 册）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (detail.collections.isEmpty()) {
                            Text("暂无纸本馆藏记录", style = MaterialTheme.typography.bodySmall)
                        } else {
                            val isMono = LocalIsMonoLineTheme.current
                            detail.collections.forEach { col ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    border = if (isMono) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
                                    color = if (isMono) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                col.locationName.ifBlank { "馆藏地未知" },
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            val stateLabel = listOf(col.processType, col.circAttrLabel)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · ")
                                            Text(
                                                stateLabel.ifBlank { "未知状态" },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (col.processType.contains("在馆")) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.error
                                            )
                                        }
                                        if (col.callNo.isNotBlank()) {
                                            Text("索书号：${col.callNo}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (col.dueDate.isNotBlank()) {
                                            Text("应还日期：${col.dueDate}", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }

                        if (detail.fields.isNotEmpty()) {
                            HorizontalDivider()
                            Text(
                                "书目信息",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            detail.fields.take(10).forEach { (k, v) ->
                                Text("$k：$v", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { campusViewModel.closeLibraryBookDetail() }) {
                    Text("关闭")
                }
            }
        )
    }
}

@Composable
private fun LibraryBookCard(
    book: LibraryBookSummary,
    onClick: () -> Unit
) {
    val isMono = LocalIsMonoLineTheme.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        border = monoCardBorder(),
        elevation = monoCardElevation(),
        colors = monoCardColors()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (book.extraBadge.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        border = if (isMono) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
                        color = if (isMono) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = book.extraBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isMono) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            val meta = buildList {
                if (book.author.isNotBlank()) add(book.author)
                if (book.publisher.isNotBlank()) add(book.publisher)
                if (book.publishYear.isNotBlank()) add(book.publishYear)
            }.joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val sub = buildList {
                if (book.callNo.isNotBlank()) add("索书号 ${book.callNo}")
                if (book.isbn.isNotBlank()) add("ISBN ${book.isbn}")
            }.joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LibraryLoanCard(
    loan: LibraryLoanItem,
    isHistory: Boolean,
    isBusy: Boolean,
    onOpenDetail: () -> Unit,
    onRenew: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail),
        border = monoCardBorder(strong = !isHistory),
        elevation = monoCardElevation(),
        colors = monoCardColors()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = loan.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            if (loan.author.isNotBlank()) {
                Text(
                    text = loan.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (isHistory) {
                    "借阅：${loan.loanDate} · 归还：${loan.returnDate.ifBlank { "-" }}"
                } else {
                    "借阅：${loan.loanDate} · 应还：${loan.dueDate.ifBlank { "-" }}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (!isHistory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            val loc = listOf(loan.locationName, loan.callNo).filter { it.isNotBlank() }.joinToString(" · ")
            if (loc.isNotBlank()) {
                Text(
                    text = loc,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!isHistory && loan.loanId.isNotBlank()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onRenew, enabled = !isBusy) {
                        Icon(Icons.Default.Autorenew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("续借本书")
                    }
                }
            }
        }
    }
}
