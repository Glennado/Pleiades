package com.dormsign.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dormsign.app.DormSignApp
import com.dormsign.app.core.geo.CoordTransform
import com.dormsign.app.core.geo.CoordType
import com.dormsign.app.core.protocol.CourseAndLessonApi
import com.dormsign.app.core.protocol.CourseInfo
import com.dormsign.app.core.protocol.DeadlineApi
import com.dormsign.app.core.protocol.FaceAndCloudApi
import com.dormsign.app.core.protocol.SignActivityInfo
import com.dormsign.app.core.protocol.SignType
import com.dormsign.app.core.signer.QrCodePayload
import com.dormsign.app.core.signer.SignDetailInfo
import com.dormsign.app.core.signer.SignLocationParam
import com.dormsign.app.core.signer.SignOutcomeStatus
import com.dormsign.app.core.signer.SignRequestParams
import com.dormsign.app.core.signer.SingleSignOutcome
import com.dormsign.app.data.AppDarkMode
import com.dormsign.app.data.AppThemeStyle
import com.dormsign.app.data.CURRENT_DISCLAIMER_VERSION
import com.dormsign.app.data.CourseRule
import com.dormsign.app.data.DormAccount
import com.dormsign.app.data.MonitorSettings
import com.dormsign.app.data.SavedClassroom
import com.dormsign.app.service.DeadlineSyncWorker
import com.dormsign.app.service.SignMonitorService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ActiveSignSheetState(
    val activity: SignActivityInfo,
    val detail: SignDetailInfo? = null,
    val isLoadingDetail: Boolean = true,
    val autoGestureCode: String = "",
    val initialQrPayload: QrCodePayload? = null,
    val outcomes: List<SingleSignOutcome> = emptyList(),
    val isSigning: Boolean = false,
    val error: String? = null
)

data class MainUiState(
    val courses: List<CourseInfo> = emptyList(),
    val currentLessonCourses: List<CourseInfo> = emptyList(),
    val isLoadingCourses: Boolean = false,
    val selectedCourse: CourseInfo? = null,
    val selectedCourseSigns: List<SignActivityInfo> = emptyList(),
    val isLoadingSigns: Boolean = false,
    val activeSignSheet: ActiveSignSheetState? = null,
    val isSyncingDeadlines: Boolean = false,
    val deadlineAccountPhone: String = "",
    val deadlineDebugSummary: String = "",
    val isAuthBusy: Boolean = false,
    val isLocatingGps: Boolean = false,
    val snackbarMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DormSignApp
    val appState = app.store.state

    private val _ui = MutableStateFlow(MainUiState())
    val ui: StateFlow<MainUiState> = _ui.asStateFlow()

    init {
        if (app.store.current.primaryAccount != null) {
            refreshCourses()
        }
    }

    fun clearMessage() {
        _ui.update { it.copy(snackbarMessage = null) }
    }

    private fun postMessage(msg: String) {
        _ui.update { it.copy(snackbarMessage = msg) }
    }

    fun loginAccount(phone: String, password: String, asPrimary: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _ui.update { it.copy(isAuthBusy = true) }
            runCatching {
                val acc = app.clientManager.loginAndSave(phone, password, asPrimary)
                if (acc.isPrimary) {
                    refreshCourses()
                }
                postMessage("已登录 ${acc.name.ifBlank { acc.phone }}")
                onDone()
            }.onFailure { err ->
                postMessage(err.message ?: "登录失败")
            }
            _ui.update { it.copy(isAuthBusy = false) }
        }
    }

    fun removeAccount(phone: String) {
        viewModelScope.launch {
            val acc = app.store.current.accounts.firstOrNull { it.phone == phone }
            if (acc != null && acc.localFacePaths.isNotEmpty()) {
                FaceAndCloudApi.deleteLocalFaceFiles(acc.localFacePaths)
            }
            app.clientManager.evictSession(phone)
            app.store.removeAccount(phone)
            postMessage("已移除账号")
        }
    }

    fun setPrimaryAccount(phone: String) {
        viewModelScope.launch {
            app.store.setPrimaryAccount(phone)
            refreshCourses()
            postMessage("已切换主账号")
        }
    }

    fun toggleAccountAutoSign(phone: String, enabled: Boolean) {
        viewModelScope.launch {
            val acc = app.store.current.accounts.firstOrNull { it.phone == phone } ?: return@launch
            app.store.upsertAccount(acc.copy(isAutoSignEnabled = enabled))
        }
    }

    fun updateAccountSchool(phone: String, fid: Int) {
        viewModelScope.launch {
            app.clientManager.updateSchoolFid(phone, fid)
            postMessage("已更新学校单位")
        }
    }

    fun fetchAccountProfileFace(phone: String) {
        viewModelScope.launch {
            val session = app.clientManager.getSession(phone) ?: return@launch
            runCatching {
                val objectId = FaceAndCloudApi.fetchProfileFaceObjectId(session)
                val cachedPath = FaceAndCloudApi.downloadCloudFaceToLocal(session, app, objectId)
                val mergedPool = if (!cachedPath.isNullOrBlank()) {
                    (session.account.localFacePaths + cachedPath).distinct()
                } else {
                    session.account.localFacePaths
                }
                app.store.upsertAccount(
                    session.account.copy(
                        faceObjectId = objectId,
                        localFacePaths = mergedPool
                    )
                )
                postMessage("已拉取 ${session.name} 的留存底照（建议再多添 2~3 张不同背景照防环境异常）")
            }.onFailure { err ->
                postMessage(err.message ?: "获取人脸照片失败")
            }
        }
    }

    fun uploadAccountFaceUris(phone: String, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val acc = app.store.current.accounts.firstOrNull { it.phone == phone } ?: return@launch
            runCatching {
                val savedPaths = FaceAndCloudApi.saveFaceUrisToLocalPool(app, phone, uris)
                if (savedPaths.isEmpty()) throw IllegalStateException("未能读取所选照片")
                val existingValid = acc.localFacePaths.filter { java.io.File(it).exists() }
                val merged = (existingValid + savedPaths).distinct()
                app.store.upsertAccount(acc.copy(localFacePaths = merged))
                postMessage("已为 ${acc.name.ifBlank { phone }} 添加 ${savedPaths.size} 张人脸照（共 ${merged.size} 张轮换）")
            }.onFailure { err ->
                postMessage(err.message ?: "保存人脸照片失败")
            }
        }
    }

    fun clearAccountFacePool(phone: String) {
        viewModelScope.launch {
            val acc = app.store.current.accounts.firstOrNull { it.phone == phone } ?: return@launch
            FaceAndCloudApi.deleteLocalFaceFiles(acc.localFacePaths)
            app.store.upsertAccount(acc.copy(localFacePaths = emptyList(), faceObjectId = null, nextFaceIndex = 0))
            postMessage("已清空 ${acc.name.ifBlank { phone }} 的人脸照片池")
        }
    }

    fun updateThemeStyle(style: AppThemeStyle) {
        viewModelScope.launch {
            app.store.update { it.copy(themeStyle = style) }
        }
    }

    fun updateDarkMode(mode: AppDarkMode) {
        viewModelScope.launch {
            app.store.update { it.copy(darkMode = mode) }
        }
    }

    fun acceptDisclaimer() {
        viewModelScope.launch {
            app.store.update { it.copy(disclaimerAcceptedVersion = CURRENT_DISCLAIMER_VERSION) }
        }
    }

    fun refreshCourses() {
        viewModelScope.launch {
            val session = app.clientManager.getPrimarySession() ?: return@launch
            _ui.update { it.copy(isLoadingCourses = true) }
            runCatching {
                val courses = CourseAndLessonApi.getCourses(session)
                var schedule = app.store.current.lessonSchedule
                val hasCampusCourseTable = app.store.current.campusCache.courseTable.cells.isNotEmpty()
                if (!hasCampusCourseTable && (schedule.lessons.isEmpty() || System.currentTimeMillis() - schedule.lastFetchTime > 3 * 86_400_000L)) {
                    runCatching {
                        schedule = CourseAndLessonApi.fetchLessonSchedule(session)
                        app.store.update { it.copy(lessonSchedule = schedule) }
                    }
                }
                val currentLessons = CourseAndLessonApi.getCurrentLessons(schedule)
                val currentCourses = CourseAndLessonApi.matchCoursesForLessons(currentLessons, courses)
                _ui.update {
                    it.copy(
                        courses = courses,
                        currentLessonCourses = currentCourses
                    )
                }
            }.onFailure { err ->
                postMessage("加载课程失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingCourses = false) }
        }
    }

    fun togglePinCourse(classId: Int) {
        viewModelScope.launch {
            app.store.update { data ->
                val next = if (classId in data.pinnedClassIds) {
                    data.pinnedClassIds - classId
                } else {
                    listOf(classId) + data.pinnedClassIds
                }
                data.copy(pinnedClassIds = next)
            }
        }
    }

    fun updateCourseRule(course: CourseInfo, classroomId: String?, autoSign: Boolean) {
        viewModelScope.launch {
            app.store.update { data ->
                val rule = CourseRule(
                    classId = course.classId,
                    courseId = course.courseId,
                    courseName = course.name,
                    defaultClassroomId = classroomId,
                    autoSignEnabled = autoSign
                )
                data.copy(courseRules = data.courseRules + (course.classId to rule))
            }
            postMessage("已保存《${course.name}》签到规则")
        }
    }

    fun openCourseActivities(course: CourseInfo) {
        viewModelScope.launch {
            val session = app.clientManager.getPrimarySession() ?: return@launch
            _ui.update {
                it.copy(
                    selectedCourse = course,
                    selectedCourseSigns = emptyList(),
                    isLoadingSigns = true
                )
            }
            runCatching {
                val res = CourseAndLessonApi.getCourseActivities(session, course)
                _ui.update { it.copy(selectedCourseSigns = res.signActivities) }
            }.onFailure { err ->
                postMessage("加载签到活动失败：${err.message}")
            }
            _ui.update { it.copy(isLoadingSigns = false) }
        }
    }

    fun closeCourseActivities() {
        _ui.update { it.copy(selectedCourse = null, selectedCourseSigns = emptyList()) }
    }

    fun openSignSheet(activity: SignActivityInfo, initialQrPayload: QrCodePayload? = null) {
        viewModelScope.launch {
            val session = app.clientManager.getPrimarySession() ?: return@launch
            val initialOutcomes = if (activity.isSignedBySelf) {
                listOf(
                    SingleSignOutcome(
                        accountPhone = session.phone,
                        accountName = session.name,
                        status = SignOutcomeStatus.ALREADY_SIGNED,
                        message = "已签到成功"
                    )
                )
            } else {
                emptyList()
            }
            _ui.update {
                it.copy(
                    activeSignSheet = ActiveSignSheetState(
                        activity = activity,
                        isLoadingDetail = true,
                        initialQrPayload = initialQrPayload,
                        outcomes = initialOutcomes
                    )
                )
            }
            runCatching {
                val detail = app.signEngine.fetchSignDetail(session, activity.activeId)
                val gestureCode = if (detail.signType == SignType.GESTURE && !activity.isSignedBySelf) {
                    app.signEngine.fetchGestureCodeFromWeixin(session, activity.activeId).orEmpty()
                } else {
                    ""
                }
                val mergedDetail = detail.copy(
                    title = detail.title.ifBlank { activity.title },
                    startTime = detail.startTime ?: activity.startTime.takeIf { it > 0L },
                    endTime = detail.endTime ?: activity.endTime,
                    attendNum = detail.attendNum ?: activity.attendNum,
                    releaseNum = detail.releaseNum ?: activity.releaseNum,
                    status = detail.status ?: activity.status
                )
                val resolved = activity.copy(
                    title = mergedDetail.title.ifBlank { activity.title },
                    signType = mergedDetail.signType,
                    classId = if (activity.classId > 0) activity.classId else mergedDetail.classId,
                    courseId = if (activity.courseId > 0L) activity.courseId else mergedDetail.courseId,
                    startTime = mergedDetail.startTime ?: activity.startTime,
                    endTime = mergedDetail.endTime ?: activity.endTime,
                    status = mergedDetail.status ?: activity.status,
                    attendNum = mergedDetail.attendNum,
                    releaseNum = mergedDetail.releaseNum
                )
                _ui.update {
                    it.copy(
                        activeSignSheet = ActiveSignSheetState(
                            activity = resolved,
                            detail = mergedDetail,
                            isLoadingDetail = false,
                            autoGestureCode = gestureCode,
                            initialQrPayload = initialQrPayload,
                            outcomes = initialOutcomes
                        )
                    )
                }
            }.onFailure { err ->
                _ui.update {
                    it.copy(
                        activeSignSheet = it.activeSignSheet?.copy(
                            isLoadingDetail = false,
                            error = err.message ?: "获取签到详情失败"
                        )
                    )
                }
            }
        }
    }

    fun openSignByActiveId(
        activeId: Long,
        classId: Int,
        courseId: Long,
        courseName: String,
        initialQrPayload: QrCodePayload? = null
    ) {
        val stub = SignActivityInfo(
            activeId = activeId,
            classId = classId,
            courseId = courseId,
            courseName = courseName.ifBlank { "通知签到" },
            title = "进行中签到",
            signType = SignType.UNKNOWN,
            startTime = System.currentTimeMillis(),
            endTime = null,
            status = 1,
            userStatus = 0,
            extContent = ""
        )
        openSignSheet(stub, initialQrPayload)
    }

    fun openSignFromScannedQr(rawQrText: String) {
        val payload = QrCodePayload.parse(rawQrText)
        val activeId = payload?.activeId
        if (payload == null || activeId == null) {
            postMessage("未能识别有效的学习通签到二维码")
            return
        }
        openSignByActiveId(activeId, 0, 0L, "扫码签到", initialQrPayload = payload)
    }

    fun closeSignSheet() {
        _ui.update { it.copy(activeSignSheet = null) }
    }

    fun executeBatchSign(
        selectedAccounts: List<DormAccount>,
        location: SignLocationParam? = null,
        photoUri: Uri? = null,
        gestureCode: String? = null,
        passwordCode: String? = null,
        qrPayload: QrCodePayload? = null,
        overrideFaceUri: Uri? = null
    ) {
        val sheet = _ui.value.activeSignSheet ?: return
        val detail = sheet.detail ?: return
        if (selectedAccounts.isEmpty()) {
            postMessage("请至少勾选一名寝室成员")
            return
        }
        viewModelScope.launch {
            _ui.update {
                it.copy(activeSignSheet = it.activeSignSheet?.copy(isSigning = true, error = null))
            }
            val currentOutcomes = sheet.outcomes.associateBy { it.accountPhone }.toMutableMap()
            app.signEngine.signForBatch(
                accounts = selectedAccounts,
                activity = sheet.activity,
                detail = detail,
                paramsForAccount = { _, session ->
                    val photoObjectId = if (photoUri != null) {
                        FaceAndCloudApi.uploadImageUri(session, app, photoUri, applyAntiDuplicateFilter = true)
                    } else {
                        null
                    }
                    val overrideFaceId = if (detail.isFaceRequired && overrideFaceUri != null) {
                        FaceAndCloudApi.uploadImageUri(session, app, overrideFaceUri, applyAntiDuplicateFilter = true)
                    } else {
                        null
                    }
                    SignRequestParams(
                        location = location,
                        photoObjectId = photoObjectId,
                        gestureCode = gestureCode,
                        passwordCode = passwordCode,
                        qrPayload = qrPayload,
                        faceObjectId = overrideFaceId
                    )
                },
                onAccountResult = { outcome ->
                    currentOutcomes[outcome.accountPhone] = outcome
                    _ui.update {
                        it.copy(
                            activeSignSheet = it.activeSignSheet?.copy(
                                outcomes = currentOutcomes.values.toList()
                            )
                        )
                    }
                }
            )
            val primaryPhone = app.store.current.primaryAccount?.phone
            val primarySigned = primaryPhone != null && currentOutcomes[primaryPhone]?.isOk == true
            val refreshedDetail = app.clientManager.getPrimarySession()?.let { primarySession ->
                runCatching { app.signEngine.fetchSignDetail(primarySession, sheet.activity.activeId) }.getOrNull()
            }
            _ui.update { state ->
                val curSheet = state.activeSignSheet
                val nextDetail = if (curSheet != null && refreshedDetail != null) {
                    val base = curSheet.detail ?: refreshedDetail
                    base.copy(
                        attendNum = refreshedDetail.attendNum ?: base.attendNum,
                        releaseNum = refreshedDetail.releaseNum ?: base.releaseNum,
                        startTime = refreshedDetail.startTime ?: base.startTime,
                        endTime = refreshedDetail.endTime ?: base.endTime,
                        status = refreshedDetail.status ?: base.status
                    )
                } else {
                    curSheet?.detail
                }
                val nextActivity = curSheet?.activity?.let { act ->
                    act.copy(
                        userStatus = if (primarySigned) 1 else act.userStatus,
                        attendNum = nextDetail?.attendNum ?: act.attendNum,
                        releaseNum = nextDetail?.releaseNum ?: act.releaseNum,
                        startTime = nextDetail?.startTime ?: act.startTime,
                        endTime = nextDetail?.endTime ?: act.endTime,
                        status = nextDetail?.status ?: act.status
                    )
                }
                val nextSigns = if (primarySigned) {
                    state.selectedCourseSigns.map { act ->
                        if (act.activeId == sheet.activity.activeId) {
                            act.copy(
                                userStatus = 1,
                                attendNum = nextDetail?.attendNum ?: act.attendNum,
                                releaseNum = nextDetail?.releaseNum ?: act.releaseNum
                            )
                        } else {
                            act
                        }
                    }
                } else {
                    state.selectedCourseSigns
                }
                state.copy(
                    selectedCourseSigns = nextSigns,
                    activeSignSheet = curSheet?.copy(
                        activity = nextActivity ?: curSheet.activity,
                        detail = nextDetail,
                        isSigning = false
                    )
                )
            }
        }
    }

    fun syncDeadlines(targetPhone: String? = null) {
        viewModelScope.launch {
            val phone = targetPhone?.takeIf { it.isNotBlank() }
                ?: _ui.value.deadlineAccountPhone.takeIf { it.isNotBlank() }
                ?: app.store.current.primaryAccount?.phone
                ?: return@launch
            val session = app.clientManager.getSession(phone) ?: return@launch
            _ui.update { it.copy(isSyncingDeadlines = true, deadlineAccountPhone = phone) }
            runCatching {
                val courses = CourseAndLessonApi.getCourses(session)
                val sync = DeadlineApi.fetchAllDeadlines(session, courses)
                val ignoredIds = app.store.current.deadlines.filter { it.isIgnored }.map { it.id }.toSet()
                val merged = sync.items.map { item ->
                    if (item.id in ignoredIds) item.copy(isIgnored = true) else item
                }
                val others = app.store.current.deadlines.filter {
                    it.accountPhone != phone || it.type == com.dormsign.app.data.DeadlineType.BOOK_DUE
                }
                app.store.update { data ->
                    data.copy(
                        deadlines = DeadlineApi.sortDeadlines(others + merged),
                        lastDeadlineSyncTime = System.currentTimeMillis()
                    )
                }
                _ui.update { it.copy(deadlineDebugSummary = sync.debugSummary) }
                postMessage("已同步 ${session.name} 的作业与考试 (${merged.size} 项)")
            }.onFailure { err ->
                postMessage("同步作业/考试失败：${err.message}")
            }
            _ui.update { it.copy(isSyncingDeadlines = false) }
        }
    }

    fun selectDeadlineAccount(phone: String) {
        _ui.update { it.copy(deadlineAccountPhone = phone) }
        if (app.store.current.deadlines.none { it.accountPhone == phone }) {
            syncDeadlines(phone)
        }
    }

    fun toggleIgnoreDeadline(id: String) {
        viewModelScope.launch {
            app.store.update { data ->
                val updated = data.deadlines.map {
                    if (it.id == id) it.copy(isIgnored = !it.isIgnored) else it
                }
                data.copy(deadlines = DeadlineApi.sortDeadlines(updated))
            }
        }
    }

    fun saveClassroom(
        id: String?,
        name: String,
        address: String,
        rawLat: Double,
        rawLng: Double,
        sourceType: CoordType
    ) {
        viewModelScope.launch {
            val bd = CoordTransform.toBd09(rawLat, rawLng, sourceType)
            val room = SavedClassroom(
                id = id ?: UUID.randomUUID().toString(),
                name = name.trim().ifBlank { "常用教室" },
                address = address.trim().ifBlank { name.trim().ifBlank { "教学楼" } },
                latitude = bd.latitude,
                longitude = bd.longitude
            )
            app.store.update { data ->
                val exists = data.classrooms.any { it.id == room.id }
                val next = if (exists) data.classrooms.map { if (it.id == room.id) room else it }
                else data.classrooms + room
                data.copy(classrooms = next)
            }
            postMessage("已保存教室「${room.name}」(BD-09)")
        }
    }

    fun deleteClassroom(id: String) {
        viewModelScope.launch {
            app.store.update { data ->
                data.copy(classrooms = data.classrooms.filterNot { it.id == id })
            }
            postMessage("已删除常用教室")
        }
    }

    fun captureCurrentGpsAsClassroom(name: String, address: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _ui.update { it.copy(isLocatingGps = true) }
            val bd = CoordTransform.getCurrentLocationAsBd09(app)
            _ui.update { it.copy(isLocatingGps = false) }
            if (bd == null) {
                postMessage("获取系统定位失败，请确认已开启定位权限与 GPS")
                return@launch
            }
            saveClassroom(null, name, address, bd.latitude, bd.longitude, CoordType.BD09)
            onDone()
        }
    }

    fun updateMonitorSettings(transform: (MonitorSettings) -> MonitorSettings) {
        viewModelScope.launch {
            val updated = app.store.update { data ->
                data.copy(monitorSettings = transform(data.monitorSettings))
            }.monitorSettings

            DeadlineSyncWorker.schedule(
                context = app,
                intervalHours = updated.deadlineSyncIntervalHours,
                enabled = updated.enableDeadlineSync
            )
            if (updated.isMonitorRunning) {
                SignMonitorService.start(app)
            }
        }
    }

    fun toggleMonitorService(enable: Boolean) {
        if (enable) {
            SignMonitorService.start(app)
            postMessage("后台签到值守已启动")
        } else {
            SignMonitorService.stop(app)
            postMessage("后台签到值守已停止")
        }
    }

    fun clearSignLogs() {
        viewModelScope.launch {
            app.store.update { it.copy(signLogs = emptyList()) }
            postMessage("已清空签到日志")
        }
    }
}
