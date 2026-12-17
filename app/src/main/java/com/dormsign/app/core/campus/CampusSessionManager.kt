package com.dormsign.app.core.campus

import com.dormsign.app.data.AppStore
import com.dormsign.app.data.CampusAccount
import com.dormsign.app.data.CampusCalendarData
import com.dormsign.app.data.CampusClassroomOptions
import com.dormsign.app.data.CampusClassroomRow
import com.dormsign.app.data.CampusCourseTableData
import com.dormsign.app.data.CampusCrypto
import com.dormsign.app.data.CampusSchoolConfig
import com.dormsign.app.data.CampusScoreData
import com.dormsign.app.data.CampusTrainingPlanData
import com.dormsign.app.data.EvaluateCourseItem
import com.dormsign.app.data.EvaluateSemesterBatch
import com.dormsign.app.data.LessonItem
import com.dormsign.app.data.LessonSchedule
import com.dormsign.app.data.PublicScheduleEntry
import com.dormsign.app.data.StoredCookie
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class CampusSessionManager(
    private val store: AppStore,
    override val config: CampusSchoolConfig = CampusSchoolConfig.TJUSTB
) : CampusProvider {
    private val cookieJar = CampusCookieJar()
    private val sessionMutex = Mutex()
    private val sessionEpoch = AtomicLong(0L)

    private val authHost = config.authServerUrl.toHttpUrl().host
    private val edusysHost = config.edusysUrl.toHttpUrl().host

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val noRedirectClient: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val authClient = CampusAuthClient(config, noRedirectClient, cookieJar)

    val libsp: LibspApi = LibspApi(
        config = config,
        baseClient = baseClient,
        noRedirectClient = noRedirectClient,
        cookieJar = cookieJar,
        requestCasTicket = { serviceUrl -> requestCasTicketOrRelogin(serviceUrl) },
        readSavedJwt = { store.current.campusAccount?.libspJwt.orEmpty() },
        saveJwt = { jwt ->
            store.update { data ->
                val cur = data.campusAccount ?: return@update data
                data.copy(campusAccount = cur.copy(libspJwt = jwt))
            }
        }
    )

    init {
        store.current.campusAccount?.let { acc ->
            cookieJar.restore(acc.casCookies)
            cookieJar.restore(acc.edusysCookies)
        }
    }

    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun toLessonSchedule(
            courseTable: CampusCourseTableData,
            calendar: CampusCalendarData
        ): LessonSchedule {
            val lessons = courseTable.cells.mapNotNull { cell ->
                val startMin = parseHhMm(cell.startAt) ?: return@mapNotNull null
                val endMin = parseHhMm(cell.endAt) ?: return@mapNotNull null
                LessonItem(
                    courseId = 0L,
                    classId = 0,
                    courseName = cell.courseName,
                    teacherName = cell.teacher,
                    location = cell.place,
                    dayOfWeek = cell.dayOfWeek,
                    startMinuteOfDay = startMin,
                    endMinuteOfDay = endMin,
                    weeks = cell.weeks.joinToString(",")
                )
            }
            return LessonSchedule(
                firstWeekDate = calendar.firstMondayEpochMs,
                lastFetchTime = System.currentTimeMillis(),
                lessons = lessons
            )
        }

        private fun parseHhMm(hhmm: String): Int? {
            val parts = hhmm.split(":")
            if (parts.size != 2) return null
            val h = parts[0].trim().toIntOrNull() ?: return null
            val m = parts[1].trim().toIntOrNull() ?: return null
            return h * 60 + m
        }
    }

    override suspend fun login(
        usercode: String,
        plainPassword: String,
        captcha: String,
        existingChallenge: CasLoginChallenge?
    ): CampusProfileBrief = withContext(Dispatchers.IO) {
        val trimmedUser = usercode.trim()
        if (trimmedUser.isEmpty()) throw CampusException("请输入统一身份认证学号/工号")
        if (plainPassword.isEmpty()) throw CampusException("请输入统一身份认证密码")

        sessionMutex.withLock {
            authClient.loginCas(trimmedUser, plainPassword, captcha, existingChallenge)
            val isTeacher = trimmedUser.length < 8 || trimmedUser.startsWith("T", ignoreCase = true)
            connectEdusysWithExistingCas(isTeacher)

            val brief = runCatching {
                val path = if (isTeacher) "/jsxsd/jsxx/queryjsxxjb" else "/jsxsd/grxx/xsxx"
                val html = edusysGetRaw(path, "${config.edusysUrl}/jsxsd/")
                EdusysHtmlParser.parseProfileBrief(html, isTeacher)
            }.getOrDefault(CampusProfileBrief())

            val encrypted = CampusCrypto.encrypt(plainPassword)
            val account = CampusAccount(
                usercode = trimmedUser,
                encryptedPassword = encrypted,
                schoolId = config.schoolId,
                studentName = brief.name,
                college = brief.college,
                className = brief.className,
                casCookies = cookieJar.exportForHost(authHost),
                edusysCookies = cookieJar.exportForHost(edusysHost),
                lastLoginTime = System.currentTimeMillis()
            )
            store.update { it.copy(campusAccount = account) }
            sessionEpoch.incrementAndGet()
            brief
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            runCatching {
                if (cookieJar.hasCookie(edusysHost, "JSESSIONID")) {
                    edusysGetRaw(
                        "/jsxsd/xk/LoginToXk?method=exit&tktime=${System.currentTimeMillis()}",
                        "${config.edusysUrl}/jsxsd/framework/xsMain.jsp"
                    )
                }
            }
            cookieJar.clearAll()
            store.update { it.copy(campusAccount = null) }
            sessionEpoch.incrementAndGet()
        }
    }

    override suspend fun fetchCourseTable(semester: String, week: String): CampusCourseTableData =
        withContext(Dispatchers.IO) {
            val account = requireAccount()
            val path = if (account.isTeacher) "/jsxsd/jskb/jskb_list.do" else "/jsxsd/xskb/xskb_list.do"
            val html = withEdusysSession {
                if (semester.isBlank() && week.isBlank()) {
                    val mainRef = if (account.isTeacher) "/jsxsd/framework/jsMain.jsp" else "/jsxsd/framework/xsMain.jsp"
                    edusysGetRaw(path, "${config.edusysUrl}$mainRef")
                } else {
                    edusysPostRaw(
                        path = path,
                        form = mapOf("zc" to week, "xnxq01id" to semester),
                        referer = "${config.edusysUrl}$path"
                    )
                }
            }
            EdusysHtmlParser.parseCourseTable(html, config, account.isTeacher)
        }

    override suspend fun fetchCalendar(semester: String): CampusCalendarData =
        withContext(Dispatchers.IO) {
            requireAccount()
            val path = "/jsxsd/jxzl/jxzl_query"
            val html = withEdusysSession {
                if (semester.isBlank()) {
                    edusysGetRaw(path, "${config.edusysUrl}/jsxsd/framework/xsMain.jsp")
                } else {
                    edusysPostRaw(
                        path = path,
                        form = mapOf("xnxq01id" to semester),
                        referer = "${config.edusysUrl}$path"
                    )
                }
            }
            EdusysHtmlParser.parseCalendar(html)
        }

    override suspend fun fetchScoreOptions(): CampusScoreQueryOptions =
        withContext(Dispatchers.IO) {
            requireAccount()
            val html = withEdusysSession {
                edusysGetRaw("/jsxsd/kscj/cjcx_query", "${config.edusysUrl}/jsxsd/kscj/cjcx_frm")
            }
            EdusysHtmlParser.parseScoreOptions(html)
        }

    override suspend fun fetchScores(
        semester: String,
        nature: String,
        courseName: String,
        showMode: String
    ): CampusScoreData = withContext(Dispatchers.IO) {
        requireAccount()
        val options = runCatching { fetchScoreOptions() }.getOrDefault(CampusScoreQueryOptions())
        val html = withEdusysSession {
            edusysPostRaw(
                path = "/jsxsd/kscj/cjcx_list",
                form = mapOf(
                    "kksj" to semester,
                    "kcxz" to nature,
                    "kcmc" to courseName,
                    "xsfs" to showMode.ifBlank { "all" }
                ),
                referer = "${config.edusysUrl}/jsxsd/kscj/cjcx_query"
            )
        }
        EdusysHtmlParser.parseScores(html, options.semesters)
    }

    suspend fun requestCasTicketOrRelogin(serviceUrl: String): String = withContext(Dispatchers.IO) {
        val account = requireAccount()
        sessionMutex.withLock {
            authClient.requestServiceTicket(serviceUrl)?.let { return@withLock it }
            val plainPwd = CampusCrypto.decrypt(account.encryptedPassword)
            if (plainPwd.isBlank()) throw CampusException("统一认证会话已过期，请重新登录")
            authClient.loginCas(account.usercode, plainPwd)
            persistCookies()
            authClient.requestServiceTicket(serviceUrl)
                ?: throw CampusException("换取统一认证单点登录凭证失败")
        }
    }

    suspend fun fetchClassroomOptions(): CampusClassroomOptions = withContext(Dispatchers.IO) {
        val account = requireAccount()
        val mainRef = if (account.isTeacher) "/jsxsd/framework/jsMain.jsp" else "/jsxsd/framework/xsMain.jsp"
        val html = withEdusysSession {
            edusysGetRaw("/jsxsd/kbxx/jsjy_query", "${config.edusysUrl}$mainRef")
        }
        val buildingsRaw = runCatching {
            withEdusysSession {
                edusysGetRaw("/jsxsd/kbxx/jsjy_processAjax?xqid=&gnqid=&requestType=jxl", "${config.edusysUrl}/jsxsd/kbxx/jsjy_query")
            }
        }.getOrDefault("[]")
        val buildings = EdusysHtmlParser.parseClassroomAjaxOptions(buildingsRaw)
        EdusysHtmlParser.parseClassroomOptions(html, buildings)
    }

    suspend fun fetchClassrooms(
        semester: String,
        timeModel: String,
        buildingId: String = "",
        weekStart: String = "",
        weekEnd: String = "",
        dayStart: String = "",
        dayEnd: String = ""
    ): List<CampusClassroomRow> = withContext(Dispatchers.IO) {
        requireAccount()
        val html = withEdusysSession {
            edusysPostRaw(
                path = "/jsxsd/kbxx/jsjy_query2",
                form = mapOf(
                    "typewhere" to "jszq",
                    "xnxqh" to semester,
                    "gnq_mh" to "",
                    "jsmc_mh" to "",
                    "syjs0601id" to "",
                    "xqbh" to "",
                    "jxqbh" to "",
                    "jslx" to "",
                    "jxlbh" to buildingId,
                    "jsbh" to "",
                    "bjfh" to "",
                    "rnrs" to "",
                    "jszt" to "",
                    "jyyx" to "",
                    "zc" to weekStart,
                    "zc2" to weekEnd,
                    "xq" to dayStart,
                    "xq2" to dayEnd,
                    "jc" to "",
                    "jc2" to "",
                    "kbjcmsid" to timeModel,
                    "ssdw" to ""
                ),
                referer = "${config.edusysUrl}/jsxsd/kbxx/jsjy_query"
            )
        }
        EdusysHtmlParser.parseClassrooms(html, config)
    }

    suspend fun fetchClassroomDetail(
        semester: String,
        timeModel: String,
        classroomCode: String,
        serialValue: String,
        dayOfWeek: Int,
        startAt: String,
        endAt: String,
        week: String = ""
    ): List<List<Pair<String, String>>> = withContext(Dispatchers.IO) {
        requireAccount()
        val params = listOf(
            "xnxqh" to semester,
            "jsbh" to classroomCode,
            "kcsj" to serialValue,
            "typewhere" to "jszq",
            "startZc" to week,
            "endZc" to week,
            "startJc" to "",
            "endJc" to "",
            "startXq" to "1",
            "endXq" to "7",
            "jszt" to "",
            "type" to "add",
            "kbjcmsid" to timeModel,
            "xq" to dayOfWeek.toString(),
            "kssj" to startAt,
            "jssj" to endAt,
            "tktime" to System.currentTimeMillis().toString()
        ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val html = withEdusysSession {
            edusysGetRaw("/jsxsd/kbxx/jsjy_jszyqk?$params", "${config.edusysUrl}/jsxsd/kbxx/jsjy_query2")
        }
        EdusysHtmlParser.parseClassroomDetail(html)
    }

    suspend fun fetchTrainingPlan(): CampusTrainingPlanData = withContext(Dispatchers.IO) {
        val account = requireAccount()
        if (account.isTeacher) throw CampusException("培养方案查询仅适用于学生账号")
        val html = withEdusysSession {
            edusysGetRaw("/jsxsd/pyfa/topyfamx", "${config.edusysUrl}/jsxsd/framework/xsMain.jsp")
        }
        EdusysHtmlParser.parseTrainingPlan(html)
    }

    suspend fun fetchPublicSchedule(
        mode: String,
        keyword: String,
        semester: String = "",
        timeModel: String = ""
    ): List<PublicScheduleEntry> = withContext(Dispatchers.IO) {
        val account = requireAccount()
        val trimmedKw = keyword.trim()
        if (trimmedKw.isEmpty()) throw CampusException("请输入查询关键字")

        val mainRef = if (account.isTeacher) "/jsxsd/framework/jsMain.jsp" else "/jsxsd/framework/xsMain.jsp"
        val (optPath, postPath, kwField) = when (mode) {
            "teacher" -> Triple("/jsxsd/kbcx/kbxx_teacher", "/jsxsd/kbcx/kbxx_teacher_ifr", "skjs")
            "lesson" -> Triple("/jsxsd/kbcx/kbxx_kc", "/jsxsd/kbcx/kbxx_kc_ifr", "kcmc")
            else -> Triple("/jsxsd/kbcx/kbxx_xzb", "/jsxsd/kbcx/kbxx_xzb_ifr", "skbj")
        }

        var resolvedSem = semester
        var resolvedModel = timeModel
        if (resolvedSem.isBlank() || resolvedModel.isBlank()) {
            val optHtml = withEdusysSession {
                edusysGetRaw(optPath, "${config.edusysUrl}$mainRef")
            }
            val (sems, models) = EdusysHtmlParser.parsePublicScheduleOptions(optHtml)
            if (resolvedSem.isBlank()) {
                resolvedSem = sems.firstOrNull { it.selected }?.value ?: sems.firstOrNull()?.value.orEmpty()
            }
            if (resolvedModel.isBlank()) {
                resolvedModel = models.firstOrNull { it.selected }?.value ?: models.firstOrNull()?.value.orEmpty()
            }
        }

        val form = mutableMapOf(
            "xnxqh" to resolvedSem,
            "kbjcmsid" to resolvedModel,
            kwField to trimmedKw,
            "zc1" to "",
            "zc2" to "",
            "skxq1" to "",
            "skxq2" to "",
            "jc1" to "",
            "jc2" to ""
        )
        val html = withEdusysSession {
            edusysPostRaw(postPath, form, "${config.edusysUrl}$optPath")
        }
        EdusysHtmlParser.parsePublicSchedule(html, mode, config)
    }

    suspend fun fetchEvaluateSemesters(): List<EvaluateSemesterBatch> = withContext(Dispatchers.IO) {
        val account = requireAccount()
        if (account.isTeacher) throw CampusException("评教仅适用于学生账号")
        val html = withEdusysSession {
            edusysGetRaw("/jsxsd/xspj/xspj_find.do", "${config.edusysUrl}/jsxsd/framework/xsMain.jsp")
        }
        EdusysHtmlParser.parseEvaluateSemesters(html)
    }

    suspend fun fetchEvaluateCourses(semesterUrl: String): List<EvaluateCourseItem> = withContext(Dispatchers.IO) {
        requireAccount()
        val html = withEdusysSession {
            edusysGetRaw(semesterUrl, "${config.edusysUrl}/jsxsd/xspj/xspj_find.do")
        }
        EdusysHtmlParser.parseEvaluateCourses(html)
    }

    suspend fun prepareEdusysWebViewSession(): Pair<String, List<StoredCookie>> = withContext(Dispatchers.IO) {
        val account = requireAccount()
        if (!cookieJar.hasCookie(edusysHost, "JSESSIONID")) {
            refreshEdusysSession(sessionEpoch.get(), account)
        }
        config.edusysUrl to cookieJar.exportForHost(edusysHost)
    }

    fun resolveEdusysFullUrl(pathOrUrl: String): String = normalizeEdusysUrl(pathOrUrl)

    private suspend fun withEdusysSession(requestBlock: () -> String): String {
        val account = requireAccount()
        if (!cookieJar.hasCookie(edusysHost, "JSESSIONID")) {
            refreshEdusysSession(sessionEpoch.get(), account)
        }
        val beforeEpoch = sessionEpoch.get()
        val firstHtml = requestBlock()
        val err = EdusysHtmlParser.detectSessionError(firstHtml) ?: return firstHtml

        if (err.contains("没有访问该页面的权限")) {
            throw CampusException(err)
        }

        // 会话失效或异地互踢：静默换票重连后重试一次
        refreshEdusysSession(beforeEpoch, account)
        val retryHtml = requestBlock()
        EdusysHtmlParser.detectSessionError(retryHtml)?.let { retryErr ->
            throw CampusException("$retryErr，请重新登录统一认证")
        }
        return retryHtml
    }

    private suspend fun refreshEdusysSession(expectedEpoch: Long, account: CampusAccount) {
        sessionMutex.withLock {
            if (sessionEpoch.get() != expectedEpoch && cookieJar.hasCookie(edusysHost, "JSESSIONID")) {
                return
            }
            val connectedByCas = runCatching {
                connectEdusysWithExistingCas(account.isTeacher)
            }.isSuccess

            if (!connectedByCas) {
                val plainPwd = CampusCrypto.decrypt(account.encryptedPassword)
                if (plainPwd.isBlank()) {
                    throw CampusException("统一认证会话已过期，请重新登录")
                }
                authClient.loginCas(account.usercode, plainPwd)
                connectEdusysWithExistingCas(account.isTeacher)
            }

            persistCookies()
            sessionEpoch.incrementAndGet()
        }
    }

    private fun connectEdusysWithExistingCas(isTeacher: Boolean) {
        val ticket = authClient.requestServiceTicket(config.edusysSsoServiceUrl)
            ?: throw CampusException("CAS 会话已失效，未能换取教务登录凭证")

        cookieJar.clearHost(edusysHost)
        cookieJar.setCookie(edusysHost, "platformMultilingual", "zh_CN")

        var nextUrl: String? = "${config.edusysSsoServiceUrl}?ticket=$ticket"
        var referer = "${config.authServerUrl}/"
        var hops = 0
        var lastCode = 0

        while (!nextUrl.isNullOrBlank() && hops < 10) {
            hops++
            val current = nextUrl!!
            nextUrl = null
            val req = Request.Builder()
                .url(current)
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", referer)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .get()
                .build()

            noRedirectClient.newCall(req).execute().use { resp ->
                lastCode = resp.code
                val loc = resp.header("Location")
                if (resp.code in 300..399 && !loc.isNullOrBlank()) {
                    nextUrl = normalizeEdusysUrl(loc)
                }
            }
            referer = current
        }

        if (lastCode != 200 || !cookieJar.hasCookie(edusysHost, "JSESSIONID")) {
            throw CampusException("教务系统 SSO 建连失败 (HTTP $lastCode)")
        }

        // 激活强智教务主框架页面，确保后续子页面不报未登录
        val mainNewPath = if (isTeacher) "/jsxsd/framework/jsMain_new.jsp?t1=1" else "/jsxsd/framework/xsMain_new.jsp?t1=1"
        val mainRef = if (isTeacher) "/jsxsd/framework/jsMain.jsp" else "/jsxsd/framework/xsMain.jsp"
        runCatching { edusysGetRaw(mainNewPath, "${config.edusysUrl}$mainRef") }
    }

    private fun edusysGetRaw(path: String, referer: String): String {
        val url = normalizeEdusysUrl(path)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", referer)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .get()
            .build()
        return baseClient.newCall(req).execute().use { resp ->
            if (resp.code == 502) throw CampusException("教务系统暂时不可用 (502)，请稍后重试")
            if (!resp.isSuccessful) throw CampusException("请求教务系统失败 (HTTP ${resp.code})")
            resp.body?.string().orEmpty()
        }
    }

    private fun edusysPostRaw(path: String, form: Map<String, String>, referer: String): String {
        val url = normalizeEdusysUrl(path)
        val body = FormBody.Builder().apply {
            form.forEach { (k, v) -> add(k, v) }
        }.build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", referer)
            .header("Origin", config.edusysUrl)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .post(body)
            .build()
        return baseClient.newCall(req).execute().use { resp ->
            if (resp.code == 502) throw CampusException("教务系统暂时不可用 (502)，请稍后重试")
            if (!resp.isSuccessful) throw CampusException("提交教务查询失败 (HTTP ${resp.code})")
            resp.body?.string().orEmpty()
        }
    }

    private fun normalizeEdusysUrl(pathOrUrl: String): String {
        val trimmed = pathOrUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return if (trimmed.startsWith("/")) "${config.edusysUrl}$trimmed" else "${config.edusysUrl}/$trimmed"
        }
        if (config.edusysUrl.startsWith("https://") && trimmed.startsWith("http://")) {
            val host = runCatching { trimmed.toHttpUrl().host }.getOrNull()
            if (host.equals(edusysHost, ignoreCase = true)) {
                return "https://" + trimmed.removePrefix("http://")
            }
        }
        return trimmed
    }

    private suspend fun persistCookies() {
        val casCookies = cookieJar.exportForHost(authHost)
        val edusysCookies = cookieJar.exportForHost(edusysHost)
        store.update { data ->
            val cur = data.campusAccount ?: return@update data
            data.copy(
                campusAccount = cur.copy(
                    casCookies = casCookies,
                    edusysCookies = edusysCookies,
                    lastLoginTime = System.currentTimeMillis()
                )
            )
        }
    }

    private fun requireAccount(): CampusAccount =
        store.current.campusAccount ?: throw CampusException("请先绑定统一身份认证账号")
}
