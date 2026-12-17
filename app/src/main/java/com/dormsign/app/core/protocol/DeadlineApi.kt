package com.dormsign.app.core.protocol

import com.dormsign.app.core.network.ensureOkBody
import com.dormsign.app.data.DeadlineItem
import com.dormsign.app.data.DeadlineType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class DeadlineSyncResult(
    val items: List<DeadlineItem>,
    val debugSummary: String
)

object DeadlineApi {
    private const val URL_STU_WORK = "https://mooc1-api.chaoxing.com/work/stu-work"
    private const val URL_ALL_TASK = "https://mooc1-api.chaoxing.com/mooc-ans/mooc2/work/all-task"
    private const val URL_EXAM_LIST_PC = "https://mooc1-api.chaoxing.com/exam-ans/exam/test/examcode/examlist"
    private const val URL_EXAM_LIST_PHONE = "https://mooc1-api.chaoxing.com/exam-ans/exam/phone/examcode"
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

    private val FULL_DATE_REGEX = Regex("""(20\d{2})[-/.](\d{1,2})[-/.](\d{1,2})\s+(\d{1,2}):(\d{2})""")
    private val SHORT_DATE_REGEX = Regex("""(?<!\d)(\d{1,2})[-/.](\d{1,2})\s+(\d{1,2}):(\d{2})""")
    private val REMAIN_DAYS_HOURS_REGEX = Regex("""剩余\s*(?:(\d+)\s*天)?\s*(?:(\d+)\s*(?:小时|时))?\s*(?:(\d+)\s*(?:分钟|分))?""")
    private val WORK_ENC_REGEX = Regex("""id=["']workEnc["'][^>]*value=["']([^"']+)["']""")

    suspend fun fetchAllDeadlines(
        session: ChaoxingSession,
        courses: List<CourseInfo>,
        includeCourseFallback: Boolean = true
    ): DeadlineSyncResult = withContext(Dispatchers.IO) {
        val resultMap = linkedMapOf<String, DeadlineItem>()
        val logs = mutableListOf<String>()

        val globalWorks = runCatching { fetchGlobalWorks(session) }
            .onFailure { logs += "聚合作业失败: ${it.message}" }
            .getOrDefault(emptyList())
        logs += "聚合作业解析 ${globalWorks.size} 条"
        globalWorks.forEach { resultMap[it.id] = it }

        if (globalWorks.isEmpty() && includeCourseFallback && courses.isNotEmpty()) {
            var courseWorkCount = 0
            for (course in courses.take(15)) {
                delay(260L)
                val list = runCatching { fetchCourseWorks(session, course) }.getOrDefault(emptyList())
                courseWorkCount += list.size
                list.forEach { resultMap[it.id] = it }
            }
            logs += "分课作业回退解析 $courseWorkCount 条"
        }

        val exams = runCatching { fetchExams(session) }
            .onFailure { logs += "考试列表失败: ${it.message}" }
            .getOrDefault(emptyList())
        logs += "考试列表解析 ${exams.size} 条"
        exams.forEach { resultMap[it.id] = it }

        val quizItems = mutableListOf<DeadlineItem>()
        for (course in courses.take(15)) {
            delay(150L)
            runCatching {
                val activities = CourseAndLessonApi.getCourseActivities(session, course)
                activities.quizActivities.forEach { quiz ->
                    val completed = quiz.userStatus in setOf(1, 2, 3) || quiz.status == 2
                    quizItems += DeadlineItem(
                        id = "quiz_${session.phone}_${quiz.activeId}",
                        type = DeadlineType.QUIZ,
                        title = quiz.title,
                        courseName = quiz.courseName,
                        courseId = quiz.courseId,
                        classId = quiz.classId,
                        deadlineMillis = quiz.endTime,
                        deadlineText = quiz.endTime?.let { formatTimestamp(it) } ?: "",
                        statusText = if (completed) "已完成/结束" else "进行中",
                        isCompleted = completed,
                        accountPhone = session.phone
                    )
                }
            }
        }
        logs += "随堂测验/活动解析 ${quizItems.size} 条"
        quizItems.forEach { resultMap[it.id] = it }

        val sorted = sortDeadlines(resultMap.values.toList())
        DeadlineSyncResult(items = sorted, debugSummary = logs.joinToString(" | "))
    }

    private fun fetchGlobalWorks(session: ChaoxingSession): List<DeadlineItem> {
        val items = mutableListOf<DeadlineItem>()
        listOf(URL_STU_WORK, URL_ALL_TASK).forEach { url ->
            val html = runCatching {
                session.newCall(Request.Builder().get().url(url).build()).execute().use { it.ensureOkBody() }
            }.getOrNull() ?: return@forEach
            val parsed = parseWorkHtml(html, session.phone, fallbackCourseName = "")
            if (parsed.isNotEmpty()) {
                items += parsed
                return items
            }
        }
        return items
    }

    private fun fetchCourseWorks(session: ChaoxingSession, course: CourseInfo): List<DeadlineItem> {
        val midUrl = "https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=${course.courseId}&clazzid=${course.classId}&cpi=${course.cpi}"
        val midHtml = session.newCall(
            Request.Builder().get().url(midUrl).header("User-Agent", DESKTOP_UA).build()
        ).execute().use { it.ensureOkBody() }
        val workEnc = WORK_ENC_REGEX.find(midHtml)?.groupValues?.getOrNull(1) ?: return emptyList()

        val listUrl = "https://mooc1-api.chaoxing.com/mooc-ans/mooc2/work/list" +
            "?courseId=${course.courseId}&classId=${course.classId}&cpi=${course.cpi}&ut=s&enc=$workEnc"
        val html = session.newCall(
            Request.Builder().get().url(listUrl).header("User-Agent", DESKTOP_UA).build()
        ).execute().use { it.ensureOkBody() }
        return parseWorkHtml(html, session.phone, fallbackCourseName = course.name, course.courseId, course.classId)
    }

    private fun fetchExams(session: ChaoxingSession): List<DeadlineItem> {
        val results = mutableListOf<DeadlineItem>()
        val pcHtml = runCatching {
            session.newCall(
                Request.Builder().get().url(URL_EXAM_LIST_PC).header("User-Agent", DESKTOP_UA).build()
            ).execute().use { it.ensureOkBody() }
        }.getOrNull()

        if (!pcHtml.isNullOrBlank()) {
            val doc = Jsoup.parse(pcHtml)
            doc.select("tr.dataTr, tbody tr").forEachIndexed { idx, row ->
                val tds = row.select("td")
                if (tds.size < 4) return@forEachIndexed
                val rowText = row.text()
                val title = tds.getOrNull(1)?.text()?.trim().orEmpty().ifBlank { tds.first()?.text()?.trim().orEmpty() }
                if (title.isBlank() || title == "考试名称" || title == "名称") return@forEachIndexed
                val statusText = tds.firstOrNull { td ->
                    val t = td.text()
                    t.contains("未") || t.contains("进行") || t.contains("完成") || t.contains("提交") || t.contains("结束") || t.contains("待")
                }?.text()?.trim().orEmpty()
                val isCompleted = isDoneStatus(statusText)
                val (deadlineMs, deadlineStr) = extractDeadlineFromText(rowText)
                val href = row.selectFirst("a[href]")?.attr("abs:href").orEmpty()
                val courseGuess = tds.getOrNull(2)?.text()?.trim().takeIf { !it.isNullOrBlank() && !it.contains("202") } ?: "课程考试"
                results += DeadlineItem(
                    id = "exam_${session.phone}_${DeviceFingerprint.md5Hex("$title|$deadlineStr|$idx")}",
                    type = DeadlineType.EXAM,
                    title = title,
                    courseName = courseGuess,
                    deadlineMillis = deadlineMs,
                    deadlineText = deadlineStr,
                    statusText = statusText.ifBlank { "考试" },
                    isCompleted = isCompleted,
                    detailUrl = href,
                    accountPhone = session.phone
                )
            }
        }

        if (results.isEmpty()) {
            val phoneHtml = runCatching {
                session.newCall(Request.Builder().get().url(URL_EXAM_LIST_PHONE).build()).execute().use { it.ensureOkBody() }
            }.getOrNull()
            if (!phoneHtml.isNullOrBlank()) {
                val doc = Jsoup.parse(phoneHtml)
                doc.select("li[data], ul li, .examList li, .bottomList li").forEachIndexed { idx, li ->
                    val text = li.text().trim()
                    if (text.length < 3) return@forEachIndexed
                    val title = li.selectFirst("p, h3, .tit, .overHidden2")?.text()?.trim().orEmpty()
                        .ifBlank { text.lineSequence().firstOrNull().orEmpty() }
                    if (title.isBlank()) return@forEachIndexed
                    val statusText = li.selectFirst(".status, span.fr, .tag")?.text()?.trim().orEmpty()
                    val (deadlineMs, deadlineStr) = extractDeadlineFromText(text)
                    results += DeadlineItem(
                        id = "exam_m_${session.phone}_${DeviceFingerprint.md5Hex("$title|$deadlineStr|$idx")}",
                        type = DeadlineType.EXAM,
                        title = title,
                        courseName = "考试安排",
                        deadlineMillis = deadlineMs,
                        deadlineText = deadlineStr,
                        statusText = statusText.ifBlank { "待查看" },
                        isCompleted = isDoneStatus(statusText) || isDoneStatus(text),
                        detailUrl = li.attr("data").ifBlank { li.selectFirst("a[href]")?.attr("href").orEmpty() },
                        accountPhone = session.phone
                    )
                }
            }
        }
        return results
    }

    private fun parseWorkHtml(
        html: String,
        accountPhone: String,
        fallbackCourseName: String,
        courseId: Long = 0L,
        classId: Int = 0
    ): List<DeadlineItem> {
        val doc = Jsoup.parse(html)
        val candidates = doc.select("li[data], .bottomList li, ul.workList li, .ulDiv li")
        val list = mutableListOf<DeadlineItem>()

        candidates.forEachIndexed { idx, li ->
            val rawText = li.text().trim()
            if (rawText.length < 2) return@forEachIndexed
            val title = extractWorkTitle(li)
            if (title.isBlank()) return@forEachIndexed

            val statusText = li.selectFirst(".status, .fr, .state, span.status, p.status")?.text()?.trim().orEmpty()
            val courseName = fallbackCourseName.ifBlank {
                li.selectFirst(".courseName, .subTit, .colorShallow, p:nth-of-type(2)")?.text()?.trim().orEmpty()
                    .replace("课程：", "")
                    .ifBlank { "学习通作业" }
            }
            val (deadlineMs, deadlineStr) = extractDeadlineFromText(rawText)
            val completed = isDoneStatus(statusText) || (statusText.isBlank() && isDoneStatus(rawText))
            val detailUrl = li.attr("data").ifBlank { li.selectFirst("a[href]")?.attr("href").orEmpty() }
            val uniqueSeed = detailUrl.ifBlank { "$courseName|$title|$idx" }

            list += DeadlineItem(
                id = "work_${accountPhone}_${DeviceFingerprint.md5Hex(uniqueSeed)}",
                type = DeadlineType.WORK,
                title = title,
                courseName = courseName,
                courseId = courseId,
                classId = classId,
                deadlineMillis = deadlineMs,
                deadlineText = deadlineStr,
                statusText = statusText.ifBlank { if (completed) "已完成" else "未完成" },
                isCompleted = completed,
                detailUrl = detailUrl,
                accountPhone = accountPhone
            )
        }
        return list
    }

    private fun extractWorkTitle(el: Element): String {
        val direct = el.selectFirst("p.overHidden2, .tit, .workTit, h3, h4, p")?.text()?.trim().orEmpty()
        if (direct.isNotBlank()) return direct
        return el.text().trim().take(60)
    }

    private fun isDoneStatus(text: String): Boolean {
        if (text.isBlank()) return false
        return listOf("已完成", "已提交", "待批阅", "已过期", "已结束", "已交").any { text.contains(it) } &&
            !text.contains("未交") && !text.contains("未完成") && !text.contains("待做")
    }

    fun extractDeadlineFromText(text: String): Pair<Long?, String> {
        val now = System.currentTimeMillis()
        val fullMatches = FULL_DATE_REGEX.findAll(text).toList()
        if (fullMatches.isNotEmpty()) {
            val m = fullMatches.last()
            val dt = runCatching {
                LocalDateTime.of(
                    m.groupValues[1].toInt(),
                    m.groupValues[2].toInt(),
                    m.groupValues[3].toInt(),
                    m.groupValues[4].toInt(),
                    m.groupValues[5].toInt()
                )
            }.getOrNull()
            if (dt != null) {
                val ms = dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                return ms to m.value
            }
        }

        val shortMatches = SHORT_DATE_REGEX.findAll(text).toList()
        if (shortMatches.isNotEmpty()) {
            val m = shortMatches.last()
            val year = LocalDate.now().year
            val dt = runCatching {
                LocalDateTime.of(
                    year,
                    m.groupValues[1].toInt(),
                    m.groupValues[2].toInt(),
                    m.groupValues[3].toInt(),
                    m.groupValues[4].toInt()
                )
            }.getOrNull()
            if (dt != null) {
                val ms = dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                return ms to formatTimestamp(ms)
            }
        }

        val remain = REMAIN_DAYS_HOURS_REGEX.find(text)
        if (remain != null) {
            val days = remain.groupValues[1].toLongOrNull() ?: 0L
            val hours = remain.groupValues[2].toLongOrNull() ?: 0L
            val mins = remain.groupValues[3].toLongOrNull() ?: 0L
            val offsetMs = ((days * 24L + hours) * 60L + mins) * 60_000L
            if (offsetMs > 0L) {
                val target = now + offsetMs
                return target to formatTimestamp(target)
            }
        }
        return null to ""
    }

    fun sortDeadlines(items: List<DeadlineItem>): List<DeadlineItem> {
        val now = System.currentTimeMillis()
        return items.sortedWith(
            compareBy<DeadlineItem>(
                { it.isIgnored },
                { it.isCompleted },
                {
                    val ddl = it.deadlineMillis
                    when {
                        ddl == null -> 1
                        ddl < now -> 2
                        else -> 0
                    }
                },
                { it.deadlineMillis ?: Long.MAX_VALUE }
            )
        )
    }

    fun formatTimestamp(ms: Long): String {
        val dt = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ms), ZoneId.systemDefault())
        return dt.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    }
}
