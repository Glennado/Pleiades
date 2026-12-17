package com.dormsign.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dormsign.app.DormSignApp
import com.dormsign.app.core.campus.CampusAiClient
import com.dormsign.app.core.campus.CampusCaptchaRequiredException
import com.dormsign.app.core.campus.CampusSessionManager
import com.dormsign.app.core.campus.CasLoginChallenge
import com.dormsign.app.core.campus.LibspApi
import com.dormsign.app.core.protocol.DeadlineApi
import com.dormsign.app.data.CampusAiConfig
import com.dormsign.app.data.CampusClassroomOptions
import com.dormsign.app.data.CampusClassroomRow
import com.dormsign.app.data.CampusCrypto
import com.dormsign.app.data.ClassroomSlotStatus
import com.dormsign.app.data.DeadlineType
import com.dormsign.app.data.EvaluateCourseItem
import com.dormsign.app.data.EvaluateSemesterBatch
import com.dormsign.app.data.LibraryBookDetail
import com.dormsign.app.data.LibraryBookSummary
import com.dormsign.app.data.LibraryLoanItem
import com.dormsign.app.data.PublicScheduleEntry
import com.dormsign.app.data.StoredCookie
import com.dormsign.app.widget.TodayScheduleWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CampusSubPage {
    HOME,
    TIMETABLE,
    SCORES,
    CALENDAR,
    LIBRARY,
    CLASSROOMS,
    TRAINING_PLAN,
    PUBLIC_SCHEDULE,
    EVALUATE
}

data class PendingCampusCaptcha(
    val usercode: String,
    val password: String,
    val imageBytes: ByteArray,
    val challenge: CasLoginChallenge,
    val hint: String = "请输入图形验证码"
)

data class EvaluateWebTarget(
    val title: String,
    val fullUrl: String,
    val baseUrl: String,
    val cookies: List<StoredCookie>
)

data class CampusUiState(
    val activeSubPage: CampusSubPage = CampusSubPage.HOME,
    val showLoginDialog: Boolean = false,
    val pendingCaptcha: PendingCampusCaptcha? = null,
    val isAuthBusy: Boolean = false,
    val isLoadingTimetable: Boolean = false,
    val isLoadingCalendar: Boolean = false,
    val isLoadingScores: Boolean = false,
    val isRefreshingAll: Boolean = false,
    // Phase 2: 图书馆
    val isLoadingLibrary: Boolean = false,
    val libraryHotKeywords: List<String> = emptyList(),
    val libraryHotBooks: List<LibraryBookSummary> = emptyList(),
    val libraryNewBooks: List<LibraryBookSummary> = emptyList(),
    val librarySearchQuery: String = "",
    val librarySearchTotal: Int = 0,
    val librarySearchResults: List<LibraryBookSummary> = emptyList(),
    val libraryRemainingQuota: Int? = null,
    val libraryHistory: List<LibraryLoanItem> = emptyList(),
    val isLoadingBookDetail: Boolean = false,
    val inspectedBookDetail: LibraryBookDetail? = null,
    // Phase 3: 空教室、培养方案、全校课表
    val isLoadingClassrooms: Boolean = false,
    val classroomOptions: CampusClassroomOptions? = null,
    val selectedClassroomBuilding: String = "",
    val classroomRows: List<CampusClassroomRow> = emptyList(),
    val inspectedClassroomDetail: List<List<Pair<String, String>>>? = null,
    val isLoadingTrainingPlan: Boolean = false,
    val isLoadingPublicSchedule: Boolean = false,
    val publicScheduleEntries: List<PublicScheduleEntry> = emptyList(),
    // Phase 4: 学生评教与 AI 成绩分析
    val isLoadingEvaluate: Boolean = false,
    val evaluateBatches: List<EvaluateSemesterBatch> = emptyList(),
    val evaluateCourses: List<EvaluateCourseItem> = emptyList(),
    val evaluateWebTarget: EvaluateWebTarget? = null,
    val isAnalyzingScores: Boolean = false,
    val snackbarMessage: String? = null
)

class CampusViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DormSignApp
    val appState = app.store.state

    private val _ui = MutableStateFlow(CampusUiState())
    val ui: StateFlow<CampusUiState> = _ui.asStateFlow()

    val schoolConfig = app.campusManager.config
    private var libraryDiscoverLoaded = false

    fun clearMessage() {
        _ui.update { it.copy(snackbarMessage = null) }
    }

    private fun postMessage(msg: String) {
        _ui.update { it.copy(snackbarMessage = msg) }
    }

    fun navigateTo(page: CampusSubPage) {
        _ui.update { it.copy(activeSubPage = page) }
        val cache = app.store.current.campusCache
        if (app.store.current.campusAccount == null) return
        when (page) {
            CampusSubPage.TIMETABLE -> {
                if (cache.courseTable.cells.isEmpty() && !_ui.value.isLoadingTimetable) {
                    refreshTimetable()
                }
                if (cache.calendar.weeks.isEmpty() && !_ui.value.isLoadingCalendar) {
                    refreshCalendar()
                }
            }
            CampusSubPage.SCORES -> {
                if (cache.scores.items.isEmpty() && !_ui.value.isLoadingScores) {
                    refreshScores()
                }
            }
            CampusSubPage.CALENDAR -> {
                if (cache.calendar.weeks.isEmpty() && !_ui.value.isLoadingCalendar) {
                    refreshCalendar()
                }
            }
            else -> Unit
        }
    }

    fun navigateHome() {
        _ui.update { it.copy(activeSubPage = CampusSubPage.HOME) }
    }

    fun openLoginDialog() {
        _ui.update { it.copy(showLoginDialog = true) }
    }

    fun dismissLoginDialog() {
        _ui.update { it.copy(showLoginDialog = false) }
    }

    fun dismissCaptcha() {
        _ui.update { it.copy(pendingCaptcha = null) }
    }

    fun loginCampus(usercode: String, password: String) {
        viewModelScope.launch {
            _ui.update { it.copy(isAuthBusy = true) }
            try {
                val brief = app.campusManager.login(usercode, password)
                _ui.update { it.copy(showLoginDialog = false, pendingCaptcha = null) }
                val label = brief.name.ifBlank { usercode.trim() }
                postMessage("统一认证绑定成功：$label")
                refreshAll(silent = true)
            } catch (e: CampusCaptchaRequiredException) {
                _ui.update {
                    it.copy(
                        showLoginDialog = false,
                        pendingCaptcha = PendingCampusCaptcha(
                            usercode = usercode.trim(),
                            password = password,
                            imageBytes = e.captchaImageBytes,
                            challenge = e.challenge,
                            hint = e.message ?: "请输入图形验证码"
                        )
                    )
                }
            } catch (e: Exception) {
                postMessage(e.message ?: "统一认证登录失败")
            } finally {
                _ui.update { it.copy(isAuthBusy = false) }
            }
        }
    }

    fun submitCaptcha(captchaText: String) {
        val pending = _ui.value.pendingCaptcha ?: return
        viewModelScope.launch {
            _ui.update { it.copy(isAuthBusy = true) }
            try {
                val brief = app.campusManager.login(
                    usercode = pending.usercode,
                    plainPassword = pending.password,
                    captcha = captchaText.trim(),
                    existingChallenge = pending.challenge
                )
                _ui.update { it.copy(pendingCaptcha = null, showLoginDialog = false) }
                postMessage("统一认证绑定成功：${brief.name.ifBlank { pending.usercode }}")
                refreshAll(silent = true)
            } catch (e: CampusCaptchaRequiredException) {
                _ui.update {
                    it.copy(
                        pendingCaptcha = pending.copy(
                            imageBytes = e.captchaImageBytes,
                            challenge = e.challenge,
                            hint = e.message ?: "验证码错误，请重新输入"
                        )
                    )
                }
            } catch (e: Exception) {
                _ui.update { it.copy(pendingCaptcha = null) }
                postMessage(e.message ?: "统一认证登录失败")
            } finally {
                _ui.update { it.copy(isAuthBusy = false) }
            }
        }
    }

    fun logoutCampus() {
        viewModelScope.launch {
            app.campusManager.logout()
            _ui.update {
                it.copy(
                    activeSubPage = CampusSubPage.HOME,
                    libraryHistory = emptyList(),
                    classroomRows = emptyList(),
                    publicScheduleEntries = emptyList(),
                    evaluateBatches = emptyList(),
                    evaluateCourses = emptyList(),
                    evaluateWebTarget = null
                )
            }
            TodayScheduleWidgetProvider.requestUpdate(app)
            postMessage("已解绑统一认证账号")
        }
    }

    fun refreshAll(silent: Boolean = false) {
        if (app.store.current.campusAccount == null) {
            if (!silent) openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshingAll = true) }
            var successCount = 0
            var lastErr: String? = null

            runCatching {
                val cal = app.campusManager.fetchCalendar()
                app.store.update { it.copy(campusCache = it.campusCache.copy(calendar = cal)) }
                successCount++
            }.onFailure { lastErr = it.message }

            runCatching {
                val table = app.campusManager.fetchCourseTable()
                app.store.update { it.copy(campusCache = it.campusCache.copy(courseTable = table)) }
                successCount++
            }.onFailure { lastErr = it.message }

            runCatching {
                val scores = app.campusManager.fetchScores()
                app.store.update { it.copy(campusCache = it.campusCache.copy(scores = scores)) }
                successCount++
            }.onFailure { lastErr = it.message }

            TodayScheduleWidgetProvider.requestUpdate(app)
            _ui.update { it.copy(isRefreshingAll = false) }
            if (!silent) {
                if (successCount > 0) {
                    postMessage("已更新教务数据（$successCount/3 项）")
                } else {
                    postMessage(lastErr ?: "刷新教务数据失败")
                }
            }
        }
    }

    fun refreshTimetable(semester: String = "", week: String = "") {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingTimetable = true) }
            runCatching {
                val table = app.campusManager.fetchCourseTable(semester, week)
                app.store.update { it.copy(campusCache = it.campusCache.copy(courseTable = table)) }
                TodayScheduleWidgetProvider.requestUpdate(app)
                postMessage("已更新课表（共 ${table.cells.size} 条排课）")
            }.onFailure { err ->
                postMessage("获取课表失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingTimetable = false) }
        }
    }

    fun refreshCalendar(semester: String = "") {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingCalendar = true) }
            runCatching {
                val cal = app.campusManager.fetchCalendar(semester)
                app.store.update { it.copy(campusCache = it.campusCache.copy(calendar = cal)) }
                TodayScheduleWidgetProvider.requestUpdate(app)
                postMessage("已更新教学周历（共 ${cal.weeks.size} 周）")
            }.onFailure { err ->
                postMessage("获取教学周历失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingCalendar = false) }
        }
    }

    fun refreshScores(semester: String = "", showMode: String = "all") {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingScores = true) }
            runCatching {
                val scores = app.campusManager.fetchScores(semester = semester, showMode = showMode)
                app.store.update { it.copy(campusCache = it.campusCache.copy(scores = scores)) }
                postMessage("已更新成绩单（共 ${scores.items.size} 门）")
            }.onFailure { err ->
                postMessage("获取成绩失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingScores = false) }
        }
    }

    fun syncScheduleToSignMonitor(onSynced: () -> Unit = {}) {
        viewModelScope.launch {
            val cache = app.store.current.campusCache
            if (cache.courseTable.cells.isEmpty()) {
                postMessage("请先获取教务课表后再同步")
                return@launch
            }
            val schedule = CampusSessionManager.toLessonSchedule(cache.courseTable, cache.calendar)
            app.store.update { it.copy(lessonSchedule = schedule) }
            TodayScheduleWidgetProvider.requestUpdate(app)
            onSynced()
            postMessage("已将教务课表（${schedule.lessons.size} 条）同步至自动签到监控")
        }
    }

    // ────────────────────────── Phase 2: 图书馆 ──────────────────────────

    fun ensureLibraryDiscoverLoaded() {
        if (libraryDiscoverLoaded || _ui.value.isLoadingLibrary) return
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingLibrary = true) }
            val hotKws = runCatching { app.campusManager.libsp.popularKeywords() }.getOrDefault(emptyList())
            val hotBooks = runCatching { app.campusManager.libsp.hotBorrows(rows = 6) }.getOrDefault(emptyList())
            val newBooks = runCatching { app.campusManager.libsp.newBooks(rows = 6) }.getOrDefault(emptyList())
            if (hotKws.isNotEmpty() || hotBooks.isNotEmpty() || newBooks.isNotEmpty()) {
                libraryDiscoverLoaded = true
            }
            _ui.update {
                it.copy(
                    isLoadingLibrary = false,
                    libraryHotKeywords = hotKws,
                    libraryHotBooks = hotBooks,
                    libraryNewBooks = newBooks
                )
            }
        }
    }

    fun searchLibraryBooks(keyword: String, searchField: String = "keyWord", onlyOnShelf: Boolean = false) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingLibrary = true, librarySearchQuery = trimmed) }
            runCatching {
                val page = app.campusManager.libsp.search(
                    keyword = trimmed,
                    searchField = searchField,
                    page = 1,
                    rows = 20,
                    onlyOnShelf = onlyOnShelf
                )
                _ui.update {
                    it.copy(
                        librarySearchTotal = page.total,
                        librarySearchResults = page.books
                    )
                }
            }.onFailure { err ->
                postMessage("检索图书失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingLibrary = false) }
        }
    }

    fun clearLibrarySearch() {
        _ui.update {
            it.copy(
                librarySearchQuery = "",
                librarySearchTotal = 0,
                librarySearchResults = emptyList()
            )
        }
    }

    fun openLibraryBookDetail(recordId: String) {
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingBookDetail = true, inspectedBookDetail = null) }
            runCatching {
                val detail = app.campusManager.libsp.bookDetailWithCollections(recordId)
                _ui.update { it.copy(inspectedBookDetail = detail) }
            }.onFailure { err ->
                postMessage("获取馆藏详情失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingBookDetail = false) }
        }
    }

    fun closeLibraryBookDetail() {
        _ui.update { it.copy(isLoadingBookDetail = false, inspectedBookDetail = null) }
    }

    fun refreshLibraryLoans() {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingLibrary = true) }
            runCatching {
                val page = app.campusManager.libsp.currentLoans()
                app.store.update { it.copy(campusCache = it.campusCache.copy(loans = page.items)) }
                _ui.update { it.copy(libraryRemainingQuota = page.remainingQuota) }
                syncLoansToDeadlinesInternal(page.items, silent = true)
                postMessage("已更新当前借阅（共 ${page.items.size} 本）")
            }.onFailure { err ->
                postMessage("获取当前借阅失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingLibrary = false) }
        }
    }

    fun refreshLibraryHistory() {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingLibrary = true) }
            runCatching {
                val page = app.campusManager.libsp.loanHistory()
                _ui.update { it.copy(libraryHistory = page.items) }
                postMessage("已加载借阅历史（共 ${page.items.size} 条）")
            }.onFailure { err ->
                postMessage("获取借阅历史失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingLibrary = false) }
        }
    }

    fun renewLibraryBooks(loanIds: List<String>) {
        if (loanIds.isEmpty()) return
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingLibrary = true) }
            runCatching {
                val msg = app.campusManager.libsp.renewBooks(loanIds)
                postMessage(msg)
                val page = app.campusManager.libsp.currentLoans()
                app.store.update { it.copy(campusCache = it.campusCache.copy(loans = page.items)) }
                syncLoansToDeadlinesInternal(page.items, silent = true)
            }.onFailure { err ->
                postMessage("续借失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingLibrary = false) }
        }
    }

    fun syncLoansToDeadlines() {
        viewModelScope.launch {
            val loans = app.store.current.campusCache.loans
            syncLoansToDeadlinesInternal(loans, silent = false)
        }
    }

    private suspend fun syncLoansToDeadlinesInternal(loans: List<LibraryLoanItem>, silent: Boolean) {
        val primaryPhone = app.store.current.primaryAccount?.phone.orEmpty()
        val ignoredIds = app.store.current.deadlines.filter { it.isIgnored }.map { it.id }.toSet()
        val bookItems = loans.mapNotNull { LibspApi.loanToDeadlineItem(it, primaryPhone) }.map { item ->
            if (item.id in ignoredIds) item.copy(isIgnored = true) else item
        }
        app.store.update { data ->
            val nonBook = data.deadlines.filter { it.type != DeadlineType.BOOK_DUE }
            data.copy(deadlines = DeadlineApi.sortDeadlines(nonBook + bookItems))
        }
        TodayScheduleWidgetProvider.requestUpdate(app)
        if (!silent) {
            postMessage("已将 ${bookItems.size} 条还书日期同步至「作业考试」DDL 提醒")
        }
    }

    // ────────────────────────── Phase 3: 空教室 / 培养方案 / 全校课表 ──────────────────────────

    fun initClassrooms(week: Int) {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingClassrooms = true) }
            runCatching {
                val opts = _ui.value.classroomOptions ?: app.campusManager.fetchClassroomOptions()
                val firstBuilding = _ui.value.selectedClassroomBuilding.ifBlank {
                    opts.buildings.firstOrNull()?.value.orEmpty()
                }
                _ui.update {
                    it.copy(
                        classroomOptions = opts,
                        selectedClassroomBuilding = firstBuilding
                    )
                }
                val defaultModel = opts.timeModels.firstOrNull { it.selected }?.value
                    ?: opts.timeModels.firstOrNull()?.value.orEmpty()
                val rows = app.campusManager.fetchClassrooms(
                    semester = opts.semester,
                    timeModel = defaultModel,
                    buildingId = firstBuilding,
                    weekStart = week.toString(),
                    weekEnd = week.toString()
                )
                _ui.update { it.copy(classroomRows = rows) }
            }.onFailure { err ->
                postMessage("加载空教室失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingClassrooms = false) }
        }
    }

    fun queryClassrooms(buildingId: String, week: Int) {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingClassrooms = true, selectedClassroomBuilding = buildingId) }
            runCatching {
                val opts = _ui.value.classroomOptions ?: app.campusManager.fetchClassroomOptions().also { fetched ->
                    _ui.update { it.copy(classroomOptions = fetched) }
                }
                val defaultModel = opts.timeModels.firstOrNull { it.selected }?.value
                    ?: opts.timeModels.firstOrNull()?.value.orEmpty()
                val rows = app.campusManager.fetchClassrooms(
                    semester = opts.semester,
                    timeModel = defaultModel,
                    buildingId = buildingId,
                    weekStart = week.toString(),
                    weekEnd = week.toString()
                )
                _ui.update { it.copy(classroomRows = rows) }
            }.onFailure { err ->
                postMessage("查询教室占用失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingClassrooms = false) }
        }
    }

    fun inspectClassroomDetail(room: CampusClassroomRow, slot: ClassroomSlotStatus, week: Int) {
        val opts = _ui.value.classroomOptions ?: return
        val model = opts.timeModels.firstOrNull { it.selected }?.value
            ?: opts.timeModels.firstOrNull()?.value.orEmpty()
        viewModelScope.launch {
            runCatching {
                val details = app.campusManager.fetchClassroomDetail(
                    semester = opts.semester,
                    timeModel = model,
                    classroomCode = room.classroomCode,
                    serialValue = slot.serialValue,
                    dayOfWeek = slot.dayOfWeek,
                    startAt = slot.startAt,
                    endAt = slot.endAt,
                    week = week.toString()
                )
                _ui.update { it.copy(inspectedClassroomDetail = details) }
            }.onFailure { err ->
                postMessage("获取教室占用详情失败：${err.message}")
            }
        }
    }

    fun closeClassroomDetail() {
        _ui.update { it.copy(inspectedClassroomDetail = null) }
    }

    fun refreshTrainingPlan() {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingTrainingPlan = true) }
            runCatching {
                val plan = app.campusManager.fetchTrainingPlan()
                app.store.update { it.copy(campusCache = it.campusCache.copy(trainingPlan = plan)) }
                postMessage("已更新培养方案（共 ${plan.groups.size} 个课程模块）")
            }.onFailure { err ->
                postMessage("获取培养方案失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingTrainingPlan = false) }
        }
    }

    fun queryPublicSchedule(mode: String, keyword: String) {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingPublicSchedule = true) }
            runCatching {
                val entries = app.campusManager.fetchPublicSchedule(mode = mode, keyword = keyword)
                _ui.update { it.copy(publicScheduleEntries = entries) }
                if (entries.isEmpty()) postMessage("未查询到相关排课记录")
            }.onFailure { err ->
                postMessage("查询全校课表失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingPublicSchedule = false) }
        }
    }

    // ────────────────────────── Phase 4: 学生评教与 AI 分析 ──────────────────────────

    fun refreshEvaluateBatches() {
        if (app.store.current.campusAccount == null) {
            openLoginDialog()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingEvaluate = true) }
            runCatching {
                val batches = app.campusManager.fetchEvaluateSemesters()
                _ui.update { it.copy(evaluateBatches = batches) }
            }.onFailure { err ->
                postMessage("获取评教批次失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingEvaluate = false) }
        }
    }

    fun loadEvaluateCourses(semesterUrl: String) {
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingEvaluate = true, evaluateCourses = emptyList()) }
            runCatching {
                val courses = app.campusManager.fetchEvaluateCourses(semesterUrl)
                _ui.update { it.copy(evaluateCourses = courses) }
            }.onFailure { err ->
                postMessage("获取评教课程列表失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingEvaluate = false) }
        }
    }

    fun openEvaluateInWebView(title: String, pathOrUrl: String) {
        viewModelScope.launch {
            runCatching {
                val (baseUrl, cookies) = app.campusManager.prepareEdusysWebViewSession()
                val fullUrl = app.campusManager.resolveEdusysFullUrl(pathOrUrl)
                _ui.update {
                    it.copy(
                        evaluateWebTarget = EvaluateWebTarget(
                            title = title,
                            fullUrl = fullUrl,
                            baseUrl = baseUrl,
                            cookies = cookies
                        )
                    )
                }
            }.onFailure { err ->
                postMessage("打开评教页失败：${err.message}")
            }
        }
    }

    fun closeEvaluateWebView() {
        _ui.update { it.copy(evaluateWebTarget = null) }
    }

    fun saveAiConfig(baseUrl: String, model: String, rawApiKey: String) {
        viewModelScope.launch {
            val current = app.store.current.campusCache.aiConfig
            val nextKey = if (rawApiKey.isNotBlank()) {
                CampusCrypto.encrypt(rawApiKey.trim())
            } else {
                current.encryptedApiKey
            }
            val updated = CampusAiConfig(
                baseUrl = baseUrl.trim().ifBlank { "https://api.deepseek.com/v1" },
                model = model.trim().ifBlank { "deepseek-chat" },
                encryptedApiKey = nextKey
            )
            app.store.update { it.copy(campusCache = it.campusCache.copy(aiConfig = updated)) }
            postMessage("AI 接口配置已安全保存")
        }
    }

    fun runAiScoreAnalysis() {
        viewModelScope.launch {
            val cache = app.store.current.campusCache
            _ui.update { it.copy(isAnalyzingScores = true) }
            runCatching {
                val report = CampusAiClient.analyzeScores(cache.aiConfig, cache.scores)
                app.store.update { it.copy(campusCache = it.campusCache.copy(lastAiScoreReport = report)) }
                postMessage("AI 成绩分析已生成")
            }.onFailure { err ->
                postMessage("AI 分析失败：${err.message}")
            }
            _ui.update { it.copy(isAnalyzingScores = false) }
        }
    }
}
