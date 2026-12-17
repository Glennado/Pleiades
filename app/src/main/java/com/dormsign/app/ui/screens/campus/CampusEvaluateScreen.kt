package com.dormsign.app.ui.screens.campus

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dormsign.app.data.EvaluateSemesterBatch
import com.dormsign.app.data.StoredCookie
import com.dormsign.app.ui.CampusUiState
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme
import com.dormsign.app.ui.theme.MonoTopBarDivider
import com.dormsign.app.ui.theme.monoCardBorder
import com.dormsign.app.ui.theme.monoCardColors
import com.dormsign.app.ui.theme.monoCardElevation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusEvaluateScreen(
    campusViewModel: CampusViewModel,
    uiState: CampusUiState
) {
    var selectedBatch by remember { mutableStateOf<EvaluateSemesterBatch?>(null) }

    LaunchedEffect(Unit) {
        if (uiState.evaluateBatches.isEmpty() && !uiState.isLoadingEvaluate) {
            campusViewModel.refreshEvaluateBatches()
        }
    }

    val webTarget = uiState.evaluateWebTarget
    BackHandler(enabled = webTarget != null || selectedBatch != null) {
        if (webTarget != null) {
            campusViewModel.closeEvaluateWebView()
            selectedBatch?.url?.takeIf { it.isNotBlank() }?.let {
                campusViewModel.loadEvaluateCourses(it)
            }
        } else {
            selectedBatch = null
        }
    }

    if (webTarget != null) {
        EvaluateWebViewScreen(
            title = webTarget.title,
            targetUrl = webTarget.fullUrl,
            baseUrl = webTarget.baseUrl,
            cookies = webTarget.cookies,
            onClose = {
                campusViewModel.closeEvaluateWebView()
                selectedBatch?.url?.takeIf { it.isNotBlank() }?.let {
                    campusViewModel.loadEvaluateCourses(it)
                }
            }
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(
                    onClick = {
                        if (selectedBatch != null) selectedBatch = null
                        else campusViewModel.navigateHome()
                    }
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            title = {
                Text(
                    if (selectedBatch == null) "学生评教" else "${selectedBatch?.semester.orEmpty()} 评教课程",
                    fontWeight = FontWeight.Bold
                )
            },
            actions = {
                IconButton(
                    onClick = {
                        val batch = selectedBatch
                        if (batch != null && batch.url.isNotBlank()) {
                            campusViewModel.loadEvaluateCourses(batch.url)
                        } else {
                            campusViewModel.refreshEvaluateBatches()
                        }
                    },
                    enabled = !uiState.isLoadingEvaluate
                ) {
                    if (uiState.isLoadingEvaluate) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新评教")
                    }
                }
            }
        )
        MonoTopBarDivider()

        val isMono = LocalIsMonoLineTheme.current
        if (uiState.isLoadingEvaluate && uiState.evaluateBatches.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (selectedBatch == null) {
            if (uiState.evaluateBatches.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("当前暂无可评教批次", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { campusViewModel.refreshEvaluateBatches() }) {
                            Text("刷新检查")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text(
                            "点击评教批次查看课程，或免登录直接打开教务评教页提交。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(uiState.evaluateBatches) { batch ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedBatch = batch
                                    if (batch.url.isNotBlank()) campusViewModel.loadEvaluateCourses(batch.url)
                                },
                            border = monoCardBorder(),
                            elevation = monoCardElevation(),
                            colors = monoCardColors()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    "${batch.semester} · ${batch.batchName.ifBlank { batch.category }}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "评教时间：${batch.startAt} ~ ${batch.endAt}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (batch.url.isNotBlank()) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            campusViewModel.openEvaluateInWebView(
                                                title = batch.batchName.ifBlank { "教务评教" },
                                                pathOrUrl = batch.url
                                            )
                                        }) {
                                            Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Text(" 免登录页内打开")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (uiState.isLoadingEvaluate) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (uiState.evaluateCourses.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("该批次暂无评教课程", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(uiState.evaluateCourses) { course ->
                        val isDone = course.submitted.contains("是") || course.evaluated.contains("是")
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = course.url.isNotBlank()) {
                                    campusViewModel.openEvaluateInWebView(course.courseName, course.url)
                                },
                            border = monoCardBorder(strong = !isDone),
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
                                        text = course.courseName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${course.teacher} · ${course.evaluateType}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    border = if (isMono && isDone) {
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    } else null,
                                    color = when {
                                        isMono && isDone -> MaterialTheme.colorScheme.surface
                                        isMono -> MaterialTheme.colorScheme.primary
                                        isDone -> Color(0xFFDCFCE7)
                                        else -> Color(0xFFFEF3C7)
                                    }
                                ) {
                                    Text(
                                        text = if (isDone) "已评(${course.score.ifBlank { "已交" }})" else "去评教",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            isMono && isDone -> MaterialTheme.colorScheme.onSurfaceVariant
                                            isMono -> MaterialTheme.colorScheme.onPrimary
                                            isDone -> Color(0xFF166534)
                                            else -> Color(0xFF92400E)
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
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EvaluateWebViewScreen(
    title: String,
    targetUrl: String,
    baseUrl: String,
    cookies: List<StoredCookie>,
    onClose: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "关闭评教页")
                }
            },
            title = { Text(title, fontWeight = FontWeight.Bold) }
        )
        MonoTopBarDivider()
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cookies.forEach { c ->
                    val path = c.host.split("|").getOrNull(1)?.ifBlank { "/" } ?: "/"
                    cm.setCookie(baseUrl, "${c.name}=${c.value}; Path=$path")
                }
                cm.flush()

                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    loadUrl(targetUrl)
                }
            }
        )
    }
}
