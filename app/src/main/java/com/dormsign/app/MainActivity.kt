package com.dormsign.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AssignmentLate
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.dormsign.app.data.CURRENT_DISCLAIMER_VERSION
import com.dormsign.app.service.NotificationHelper
import com.dormsign.app.ui.CampusViewModel
import com.dormsign.app.ui.MainViewModel
import com.dormsign.app.ui.screens.ClassroomsAndSettingsScreen
import com.dormsign.app.ui.screens.CoursesScreen
import com.dormsign.app.ui.screens.DeadlinesScreen
import com.dormsign.app.ui.screens.DisclaimerScreen
import com.dormsign.app.ui.screens.DormMembersScreen
import com.dormsign.app.ui.screens.LoginScreen
import com.dormsign.app.ui.screens.campus.CampusScreen
import com.dormsign.app.ui.theme.DormSignTheme
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme

private data class MainTab(
    val label: String,
    val icon: ImageVector
)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val campusViewModel: CampusViewModel by viewModels()
    private var requestedTabIndex by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val appState by viewModel.appState.collectAsState()
            val uiState by viewModel.ui.collectAsState()
            val campusUiState by campusViewModel.ui.collectAsState()

            DormSignTheme(
                themeStyle = appState.themeStyle,
                darkMode = appState.darkMode
            ) {
                val isMono = LocalIsMonoLineTheme.current
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(uiState.snackbarMessage) {
                    uiState.snackbarMessage?.let { msg ->
                        snackbarHostState.showSnackbar(msg)
                        viewModel.clearMessage()
                    }
                }

                LaunchedEffect(campusUiState.snackbarMessage) {
                    campusUiState.snackbarMessage?.let { msg ->
                        snackbarHostState.showSnackbar(msg)
                        campusViewModel.clearMessage()
                    }
                }

                if (appState.disclaimerAcceptedVersion < CURRENT_DISCLAIMER_VERSION) {
                    DisclaimerScreen(
                        isReadOnly = false,
                        onAccept = { viewModel.acceptDisclaimer() },
                        onExit = { finishAffinity() }
                    )
                } else if (appState.primaryAccount == null) {
                    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
                        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                            LoginScreen(
                                isBusy = uiState.isAuthBusy,
                                onLogin = { phone, pwd ->
                                    viewModel.loginAccount(phone, pwd, asPrimary = true)
                                }
                            )
                        }
                    }
                } else {
                    val tabs = remember {
                        listOf(
                            MainTab("签到", Icons.Default.CheckBox),
                            MainTab("作业考试", Icons.Default.AssignmentLate),
                            MainTab("寝室", Icons.Default.Group),
                            MainTab("教室设置", Icons.Default.Settings),
                            MainTab("校园", Icons.Default.School)
                        )
                    }
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            Column {
                                if (isMono) {
                                    HorizontalDivider(
                                        thickness = 1.dp,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                NavigationBar(
                                    containerColor = if (isMono) {
                                        MaterialTheme.colorScheme.surface
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    tonalElevation = if (isMono) 0.dp else 3.dp
                                ) {
                                    tabs.forEachIndexed { index, tab ->
                                        NavigationBarItem(
                                            selected = requestedTabIndex == index,
                                            onClick = { requestedTabIndex = index },
                                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                                            label = { Text(tab.label) },
                                            colors = if (isMono) {
                                                NavigationBarItemDefaults.colors(
                                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else {
                                                NavigationBarItemDefaults.colors()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            when (requestedTabIndex) {
                                0 -> CoursesScreen(viewModel, appState, uiState)
                                1 -> DeadlinesScreen(viewModel, appState, uiState)
                                2 -> DormMembersScreen(viewModel, appState, uiState)
                                3 -> ClassroomsAndSettingsScreen(viewModel, appState, uiState)
                                4 -> CampusScreen(
                                    campusViewModel = campusViewModel,
                                    appState = appState,
                                    uiState = campusUiState,
                                    onScheduleSynced = { viewModel.refreshCourses() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val tab = intent.getStringExtra(NotificationHelper.EXTRA_NAV_TAB)
        if (tab == "deadlines") {
            requestedTabIndex = 1
            return
        }
        val activeId = intent.getLongExtra(NotificationHelper.EXTRA_ACTIVE_ID, 0L)
        if (activeId > 0L) {
            requestedTabIndex = 0
            val classId = intent.getIntExtra(NotificationHelper.EXTRA_CLASS_ID, 0)
            val courseId = intent.getLongExtra(NotificationHelper.EXTRA_COURSE_ID, 0L)
            val courseName = intent.getStringExtra(NotificationHelper.EXTRA_COURSE_NAME).orEmpty()
            viewModel.openSignByActiveId(activeId, classId, courseId, courseName)
        }
    }
}
