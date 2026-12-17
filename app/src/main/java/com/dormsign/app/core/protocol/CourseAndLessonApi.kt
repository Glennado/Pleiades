package com.dormsign.app.core.protocol

import com.dormsign.app.core.network.ChaoxingException
import com.dormsign.app.core.network.arr
import com.dormsign.app.core.network.asObjOrNull
import com.dormsign.app.core.network.ensureOkBody
import com.dormsign.app.core.network.intVal
import com.dormsign.app.core.network.longVal
import com.dormsign.app.core.network.obj
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.core.network.str
import com.dormsign.app.data.LessonItem
import com.dormsign.app.data.LessonSchedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class CourseInfo(
    val courseId: Long,
    val classId: Int,
    val name: String,
    val teacher: String,
    val coverUrl: String,
    val cpi: Long
)

enum class SignType(val otherId: String, val displayName: String) {
    CLICK_OR_PHOTO("0", "普通/拍照签到"),
    QRCODE("2", "二维码签到"),
    GESTURE("3", "手势签到"),
    LOCATION("4", "位置签到"),
    PASSWORD("5", "签到码签到"),
    UNKNOWN("-1", "其他签到");

    companion object {
        fun fromOtherId(otherId: String?): SignType =
            entries.firstOrNull { it.otherId == otherId } ?: UNKNOWN

        fun fromTypeName(name: String): SignType = when {
            name.contains("位置") -> LOCATION
            name.contains("二维码") -> QRCODE
            name.contains("手势") -> GESTURE
            name.contains("密码") || name.contains("签到码") -> PASSWORD
            name.contains("拍照") || name.contains("普通") || name.contains("点击") -> CLICK_OR_PHOTO
            else -> UNKNOWN
        }
    }
}

data class SignActivityInfo(
    val activeId: Long,
    val classId: Int,
    val courseId: Long,
    val courseName: String,
    val title: String,
    val signType: SignType,
    val startTime: Long,
    val endTime: Long?,
    val status: Int,
    val userStatus: Int,
    val extContent: String,
    val isOldSignVersion: Boolean = false,
    val chatId: Long? = null,
    val attendNum: Int? = null,
    val releaseNum: Int? = null
) {
    val isOngoing: Boolean get() = status == 1
    val isSignedBySelf: Boolean get() = userStatus in setOf(1, 2, 3, 9)
}

data class CourseQuizActivity(
    val activeId: Long,
    val classId: Int,
    val courseId: Long,
    val courseName: String,
    val title: String,
    val type: Int,
    val endTime: Long?,
    val status: Int,
    val userStatus: Int
)

data class CourseActivitiesResult(
    val signActivities: List<SignActivityInfo>,
    val quizActivities: List<CourseQuizActivity>
)

object CourseAndLessonApi {
    private val URL_COURSE_LIST =
        "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1".toHttpUrl()
    private val URL_ACTIVITY_LIST =
        "https://mobilelearn.chaoxing.com/v2/apis/active/student/activelist?fid=0&showNotStartedActive=0".toHttpUrl()
    private val URL_MY_LESSONS =
        "https://kb.chaoxing.com/pc/curriculum/getMyLessons".toHttpUrl()

    suspend fun getCourses(session: ChaoxingSession): List<CourseInfo> = withContext(Dispatchers.IO) {
        fun executeFetch(): List<CourseInfo>? {
            val raw = session.newCall(Request.Builder().get().url(URL_COURSE_LIST).build()).execute().use {
                it.ensureOkBody()
            }
            val json = parseJsonObject(raw)
            val channels = json.arr("channelList")
            if (json.intVal("result") == 0 || channels == null) return null

            return channels.mapNotNull { elem ->
                val item = elem.asObjOrNull() ?: return@mapNotNull null
                if (!item.containsKey("cataName")) return@mapNotNull null
                val content = item.obj("content") ?: return@mapNotNull null
                val courseData = content.obj("course")?.arr("data")?.firstOrNull()?.asObjOrNull()
                    ?: return@mapNotNull null
                val courseId = courseData.longVal("id") ?: return@mapNotNull null
                val classId = content.intVal("id") ?: return@mapNotNull null
                CourseInfo(
                    courseId = courseId,
                    classId = classId,
                    name = courseData.str("name").orEmpty(),
                    teacher = courseData.str("teacherfactor").orEmpty(),
                    coverUrl = courseData.str("imageurl").orEmpty().replace("http://", "https://"),
                    cpi = content.longVal("cpi") ?: 0L
                )
            }
        }

        executeFetch() ?: run {
            if (!session.reLogin()) throw ChaoxingException("登录已过期，请重新登录")
            executeFetch() ?: throw ChaoxingException("获取课程列表失败")
        }
    }

    suspend fun getCourseActivities(
        session: ChaoxingSession,
        course: CourseInfo
    ): CourseActivitiesResult = withContext(Dispatchers.IO) {
        val url = URL_ACTIVITY_LIST.newBuilder()
            .addQueryParameter("courseId", course.courseId.toString())
            .addQueryParameter("classId", course.classId.toString())
            .build()
        val raw = session.newCall(Request.Builder().get().url(url).build()).execute().use {
            it.ensureOkBody()
        }
        val data = parseJsonObject(raw).obj("data")
            ?: throw ChaoxingException("解析课程活动失败")
        val ext = data.obj("ext")?.toString() ?: ""
        val activeList = data.arr("activeList").orEmpty()

        val signs = mutableListOf<SignActivityInfo>()
        val quizzes = mutableListOf<CourseQuizActivity>()

        activeList.forEach { elem ->
            val obj = elem.asObjOrNull() ?: return@forEach
            val type = obj.intVal("type") ?: return@forEach
            val activeId = obj.longVal("id") ?: return@forEach
            val status = obj.intVal("status") ?: 0
            val userStatus = obj.intVal("userStatus") ?: 0
            val endTime = obj.longVal("endTime")?.takeIf { it > 0L }

            if (type == 2 || type == 74) {
                signs += SignActivityInfo(
                    activeId = activeId,
                    classId = course.classId,
                    courseId = course.courseId,
                    courseName = course.name,
                    title = obj.str("nameOne").orEmpty().ifBlank { "签到" },
                    signType = SignType.fromOtherId(obj.str("otherId")),
                    startTime = obj.longVal("startTime") ?: 0L,
                    endTime = endTime,
                    status = status,
                    userStatus = userStatus,
                    extContent = ext,
                    attendNum = obj.intVal("attendNum") ?: obj.intVal("attendCount"),
                    releaseNum = obj.intVal("releaseNum") ?: obj.intVal("totalNum")
                )
            } else if (type == 19 || type == 42) {
                quizzes += CourseQuizActivity(
                    activeId = activeId,
                    classId = course.classId,
                    courseId = course.courseId,
                    courseName = course.name,
                    title = obj.str("nameOne").orEmpty().ifBlank { if (type == 19) "随堂测验" else "课堂作业" },
                    type = type,
                    endTime = endTime,
                    status = status,
                    userStatus = userStatus
                )
            }
        }
        CourseActivitiesResult(
            signActivities = signs.sortedByDescending { it.startTime },
            quizActivities = quizzes
        )
    }

    suspend fun fetchLessonSchedule(session: ChaoxingSession): LessonSchedule = withContext(Dispatchers.IO) {
        val url = URL_MY_LESSONS.newBuilder()
            .addQueryParameter("curTime", System.currentTimeMillis().toString())
            .build()
        val raw = session.newCall(Request.Builder().get().url(url).build()).execute().use {
            it.ensureOkBody()
        }
        val data = parseJsonObject(raw).obj("data") ?: throw ChaoxingException("解析课表失败")
        val curriculum = data.obj("curriculum") ?: throw ChaoxingException("解析课表时间失败")
        val sectionTimes = curriculum.arr("lessonTimeConfigArray")
            ?.map { it.toString().trim('"') }
            .orEmpty()
        val lessons = data.arr("lessonArray").orEmpty().mapNotNull { elem ->
            val obj = elem.asObjOrNull() ?: return@mapNotNull null
            val name = obj.str("name") ?: return@mapNotNull null
            val dayOfWeek = obj.intVal("dayOfWeek") ?: return@mapNotNull null
            val beginNumber = obj.intVal("beginNumber") ?: return@mapNotNull null
            if (dayOfWeek <= 0 || beginNumber <= 0) return@mapNotNull null
            val length = (obj.intVal("length") ?: 1).coerceAtLeast(1)
            val startMin = sectionTimes.getOrNull(beginNumber - 1)?.let { parseMinute(it, true) }
                ?: return@mapNotNull null
            val endMin = sectionTimes.getOrNull(beginNumber + length - 2)?.let { parseMinute(it, false) }
                ?: return@mapNotNull null
            LessonItem(
                courseId = obj.longVal("courseId") ?: 0L,
                classId = obj.intVal("classId") ?: 0,
                courseName = name,
                teacherName = obj.str("teacherName").orEmpty(),
                location = obj.str("location").orEmpty(),
                dayOfWeek = dayOfWeek,
                startMinuteOfDay = startMin,
                endMinuteOfDay = endMin,
                weeks = obj.str("weeks").orEmpty()
            )
        }
        LessonSchedule(
            firstWeekDate = curriculum.longVal("firstWeekDate") ?: 0L,
            lastFetchTime = System.currentTimeMillis(),
            lessons = lessons
        )
    }

    fun getCurrentLessons(
        schedule: LessonSchedule,
        beforeMinutes: Int = 25,
        afterMinutes: Int = 25
    ): List<LessonItem> {
        if (schedule.lessons.isEmpty()) return emptyList()
        val now = LocalDateTime.now()
        val dow = now.dayOfWeek.value
        val minuteOfDay = now.hour * 60 + now.minute
        val currentWeek = currentWeekOfSemester(schedule.firstWeekDate)
        return schedule.lessons.filter { lesson ->
            val weekMatched = lesson.weeks.isBlank() ||
                lesson.weeks.split(",").map { it.trim() }.contains(currentWeek.toString())
            lesson.dayOfWeek == dow &&
                weekMatched &&
                minuteOfDay in (lesson.startMinuteOfDay - beforeMinutes)..(lesson.endMinuteOfDay + afterMinutes)
        }
    }

    fun matchCoursesForLessons(lessons: List<LessonItem>, courses: List<CourseInfo>): List<CourseInfo> {
        val result = linkedMapOf<Int, CourseInfo>()
        lessons.forEach { lesson ->
            if (lesson.classId > 0) {
                val exact = courses.firstOrNull { it.classId == lesson.classId }
                if (exact != null) {
                    result[exact.classId] = exact
                    return@forEach
                }
            }
            val normLesson = normalizeName(lesson.courseName)
            courses.filter { c ->
                val normCourse = normalizeName(c.name)
                normLesson.isNotEmpty() && normCourse.isNotEmpty() &&
                    (normCourse.contains(normLesson) || normLesson.contains(normCourse))
            }.forEach { c -> result[c.classId] = c }
        }
        return result.values.toList()
    }

    private fun currentWeekOfSemester(firstWeekDate: Long): Int {
        if (firstWeekDate <= 0L) return 1
        val today = LocalDateTime.now().toLocalDate().atStartOfDay()
        val start = Instant.ofEpochMilli(firstWeekDate).atZone(ZoneId.systemDefault()).toLocalDate().atStartOfDay()
        return (ChronoUnit.DAYS.between(start, today) / 7).toInt() + 1
    }

    private fun parseMinute(range: String, isStart: Boolean): Int? {
        val part = if (isStart) range.substringBefore("-") else range.substringAfter("-", "")
        val pieces = part.split(":")
        if (pieces.size != 2) return null
        val h = pieces[0].trim().toIntOrNull() ?: return null
        val m = pieces[1].trim().toIntOrNull() ?: return null
        return h * 60 + m
    }

    private fun normalizeName(raw: String): String =
        raw.lowercase()
            .filter { !it.isWhitespace() && it !in "()（）[]【】《》<>·._-—~、，" }
            .replace(Regex("(一|二|三|四|五|六|七|八|九|十|\\d+|i{1,3}|iv|v)+$"), "")
}
