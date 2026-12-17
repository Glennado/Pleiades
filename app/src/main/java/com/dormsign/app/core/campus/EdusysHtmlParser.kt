package com.dormsign.app.core.campus

import com.dormsign.app.core.network.AppJson
import com.dormsign.app.core.network.asObjOrNull
import com.dormsign.app.core.network.str
import com.dormsign.app.data.CampusCalendarData
import com.dormsign.app.data.CampusCalendarWeek
import com.dormsign.app.data.CampusClassroomOptions
import com.dormsign.app.data.CampusClassroomRow
import com.dormsign.app.data.CampusCourseCell
import com.dormsign.app.data.CampusCourseTableData
import com.dormsign.app.data.CampusOption
import com.dormsign.app.data.CampusSchoolConfig
import com.dormsign.app.data.CampusScoreData
import com.dormsign.app.data.CampusScoreItem
import com.dormsign.app.data.CampusScoreSummary
import com.dormsign.app.data.CampusTrainingPlanData
import com.dormsign.app.data.ClassroomSlotStatus
import com.dormsign.app.data.EvaluateCourseItem
import com.dormsign.app.data.EvaluateSemesterBatch
import com.dormsign.app.data.PublicScheduleEntry
import com.dormsign.app.data.TrainingPlanCourse
import com.dormsign.app.data.TrainingPlanGroup
import kotlinx.serialization.json.jsonArray
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class SemesterScoreGroup(
    val semester: String,
    val items: List<CampusScoreItem>,
    val arithmeticAvg: Double?,
    val weightedAvg: Double?,
    val totalCredits: Double
)

object EdusysHtmlParser {
    private val COURSE_DIVIDER_REGEX = Regex("-{5,}")
    private val DATE_ZH_REGEX = Regex("""(\d{4})\D+(\d{1,2})\D+(\d{1,2})""")

    fun detectSessionError(html: String): String? {
        if (html.isBlank()) return "教务系统返回空内容"
        return when {
            html.contains("您的账号在其它地方登录") -> "教务账号在其它地方登录"
            html.contains("请先登录系统") -> "教务会话已过期"
            html.contains("authserver.tjustb.cn/authserver/login") -> "教务会话已过期"
            html.contains("用户名或密码错误") || html.contains("该帐号不存在或密码错误") -> "账号或密码错误"
            html.contains("非法访问") -> "当前账号身份没有访问该页面的权限"
            else -> null
        }
    }

    fun parseCourseTable(
        html: String,
        config: CampusSchoolConfig,
        isTeacher: Boolean = false
    ): CampusCourseTableData {
        val doc = Jsoup.parse(html)
        val weekOptions = parseSelectOptions(doc, "select#zc, select[name=zc]")
        val semesterOptions = parseSelectOptions(doc, "select#xnxq01id, select[name=xnxq01id]")
        val selectedSemester = semesterOptions.firstOrNull { it.selected }?.value
            ?: semesterOptions.firstOrNull()?.value.orEmpty()
        val selectedWeek = weekOptions.firstOrNull { it.selected }?.value.orEmpty()

        val table = doc.selectFirst("table#kbtable")
            ?: doc.select("table").firstOrNull { it.select(".kbcontent").isNotEmpty() }
            ?: doc.selectFirst("table")

        val cells = mutableListOf<CampusCourseCell>()
        var tips = ""

        if (table != null) {
            val rows = table.select("tr")
            var slotIdx = 0
            for (rowIndex in 1 until rows.size) {
                val row = rows[rowIndex]
                val tds = row.select("td")
                if (tds.isEmpty()) continue
                if (tds.size == 1) {
                    val text = cleanText(tds.first()?.text().orEmpty())
                    if (text.isNotBlank()) tips = text
                    continue
                }
                if (slotIdx >= config.slots.size) {
                    val remark = cleanText(row.text())
                    if (remark.isNotBlank() && tips.isBlank()) tips = remark
                    continue
                }
                val slotTime = config.slots[slotIdx]
                val dayTds = if (tds.size >= 8) tds.drop(1) else tds
                val dayCount = minOf(dayTds.size, 7)
                for (dayIdx in 0 until dayCount) {
                    val td = dayTds[dayIdx]
                    val container = td.selectFirst("div.kbcontent") ?: td
                    cells += parseCourseCellDiv(
                        container = container,
                        dayOfWeek = dayIdx + 1,
                        slotIndex = slotIdx,
                        startAt = slotTime.startAt,
                        endAt = slotTime.endAt,
                        isTeacher = isTeacher
                    )
                }
                slotIdx++
            }
        }

        return CampusCourseTableData(
            semester = selectedSemester,
            weekFilter = selectedWeek,
            cells = cells,
            semesterOptions = semesterOptions,
            weekOptions = weekOptions,
            tips = tips,
            fetchedAt = System.currentTimeMillis()
        )
    }

    private fun parseCourseCellDiv(
        container: Element,
        dayOfWeek: Int,
        slotIndex: Int,
        startAt: String,
        endAt: String,
        isTeacher: Boolean
    ): List<CampusCourseCell> {
        val rawHtml = container.html().trim()
        if (cleanText(container.text()).isBlank()) return emptyList()

        val segments = rawHtml.split(COURSE_DIVIDER_REGEX).map { it.trim() }.filter { it.isNotBlank() }
        val result = mutableListOf<CampusCourseCell>()

        for (seg in segments) {
            val frag = Jsoup.parseBodyFragment(seg).body()
            if (cleanText(frag.text()).isBlank()) continue

            val teacher = cleanText(frag.selectFirst("font[title*=老师], font[title*=教师]")?.text().orEmpty())
            val weekSectionRaw = cleanText(frag.selectFirst("font[title*=周次]")?.text().orEmpty())
            val placeRaw = cleanText(frag.selectFirst("font[title*=教室]")?.text().orEmpty())
            val place = if (isTeacher) placeRaw.substringBefore("[").trim() else placeRaw

            val courseName = extractCourseNameFromSegment(frag)
            if (courseName.isBlank()) continue

            val sectionText = Regex("""\[([^\]]+)节?\]""").find(weekSectionRaw)?.groupValues?.getOrNull(1)
                ?: Regex("""\[([\d-]+)\]节""").find(placeRaw)?.groupValues?.getOrNull(1)
                ?: ""
            val weeksText = weekSectionRaw.substringBefore("[").trim()
            val parsedWeeks = parseWeeksExpression(weekSectionRaw)

            result += CampusCourseCell(
                courseName = normalizeCourseName(courseName),
                teacher = teacher,
                weeksText = weeksText,
                weeks = parsedWeeks,
                sectionText = sectionText,
                place = place,
                dayOfWeek = dayOfWeek,
                slotIndex = slotIndex,
                startAt = startAt,
                endAt = endAt
            )
        }
        return result
    }

    private fun extractCourseNameFromSegment(body: Element): String {
        val clone = body.clone()
        clone.select("font, input, script").remove()
        val lines = clone.html()
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .let { Jsoup.parse(it).text() }
            .lines()
            .map { cleanText(it) }
            .filter { it.isNotBlank() && !it.startsWith("总学时") && !it.contains("班:") }
        if (lines.isNotEmpty()) return lines.first()
        return cleanText(body.ownText())
    }

    private fun normalizeCourseName(raw: String): String {
        return raw.trim()
            .replace(Regex("""P$"""), "(P)")
            .replace(Regex("""O$"""), "(O)")
    }

    fun parseWeeksExpression(raw: String): List<Int> {
        val cleaned = raw
            .substringBefore("[")
            .replace("（", "(")
            .replace("）", ")")
            .replace("，", ",")
            .replace("、", ",")
            .trim()
        if (cleaned.isBlank()) return emptyList()

        val result = linkedSetOf<Int>()
        val parts = cleaned.split(",")
        for (part in parts) {
            val isOdd = part.contains("单")
            val isEven = part.contains("双")
            val pure = part.replace(Regex("""[^\d-]"""), "").trim()
            if (pure.isBlank()) continue

            if (pure.contains("-")) {
                val bounds = pure.split("-").mapNotNull { it.toIntOrNull() }
                if (bounds.size >= 2) {
                    val start = minOf(bounds[0], bounds[1]).coerceAtLeast(1)
                    val end = maxOf(bounds[0], bounds[1]).coerceAtMost(30)
                    for (w in start..end) {
                        if (isOdd && w % 2 == 0) continue
                        if (isEven && w % 2 != 0) continue
                        result += w
                    }
                }
            } else {
                pure.toIntOrNull()?.takeIf { it in 1..30 }?.let { result += it }
            }
        }
        return result.sorted()
    }

    fun parseCalendar(html: String): CampusCalendarData {
        val doc = Jsoup.parse(html)
        val semesterOptions = parseSelectOptions(doc, "select[name=xnxq01id], select#xnxq01id, select")
        val selectedOpt = semesterOptions.firstOrNull { it.selected } ?: semesterOptions.firstOrNull()
        val selectedSemester = selectedOpt?.value.orEmpty()

        val title = Regex("""(\d{4}[^\n<>]{0,24})教学周历""").find(doc.text())?.groupValues?.getOrNull(1)?.trim()
            ?.let { "${it}教学周历" }
            ?: selectedOpt?.name?.let { "$it 教学周历" }
            ?: "教学周历"

        val weeks = mutableListOf<CampusCalendarWeek>()
        val rows = doc.select("table tr")
        var weekCounter = 0

        for (row in rows) {
            val dateTds = row.select("td[title]")
            if (dateTds.size < 7) continue
            val parsedDates = dateTds.take(7).mapNotNull { td -> parseChineseDate(td.attr("title")) }
            if (parsedDates.size < 7) continue

            weekCounter++
            val firstCell = row.selectFirst("td:not([title])")
            val weekTitle = cleanText(firstCell?.text().orEmpty()).ifBlank { "第${weekCounter}周" }
            val remark = cleanText(row.selectFirst("textarea")?.text().orEmpty())

            weeks += CampusCalendarWeek(
                weekNumber = weekCounter,
                title = weekTitle,
                dates = parsedDates,
                remark = remark
            )
        }

        val firstMondayEpochMs = weeks.firstOrNull()?.dates?.firstOrNull()?.let { dateStr ->
            runCatching {
                LocalDate.parse(dateStr)
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            }.getOrDefault(0L)
        } ?: 0L

        val tips = doc.select("td").firstOrNull { it.text().contains("周历编制") }?.text()?.let(::cleanText).orEmpty()

        return CampusCalendarData(
            title = title,
            semester = selectedSemester,
            firstMondayEpochMs = firstMondayEpochMs,
            weeks = weeks,
            semesterOptions = semesterOptions,
            tips = tips,
            fetchedAt = System.currentTimeMillis()
        )
    }

    fun parseScoreOptions(html: String): CampusScoreQueryOptions {
        val doc = Jsoup.parse(html)
        return CampusScoreQueryOptions(
            semesters = parseSelectOptions(doc, "select#kksj, select[name=kksj]"),
            natures = parseSelectOptions(doc, "select#kcxz, select[name=kcxz]"),
            showModes = parseSelectOptions(doc, "select#xsfs, select[name=xsfs]")
        )
    }

    fun parseScores(html: String, semesterOptions: List<CampusOption> = emptyList()): CampusScoreData {
        if (html.contains("已启用注册状态控制")) {
            throw CampusException("教务系统已启用注册状态控制，当前无法查询成绩")
        }
        val doc = Jsoup.parse(html)
        if (html.contains("未查询到数据")) {
            return CampusScoreData(
                summary = CampusScoreSummary(),
                items = emptyList(),
                semesterOptions = semesterOptions,
                fetchedAt = System.currentTimeMillis()
            )
        }

        val flatText = doc.text().replace("\u00A0", " ")
        val summary = CampusScoreSummary(
            courseCount = Regex("""所修门数[:：]\s*([\d.]+)""").find(flatText)?.groupValues?.getOrNull(1).orEmpty(),
            totalCredits = Regex("""所修总学分[:：]\s*([\d.]+)""").find(flatText)?.groupValues?.getOrNull(1).orEmpty(),
            officialGpa = Regex("""平均学分绩点[:：]\s*([\d.]+)""").find(flatText)?.groupValues?.getOrNull(1).orEmpty(),
            officialAvgScore = Regex("""平均成绩[:：]\s*([\d.]+)""").find(flatText)?.groupValues?.getOrNull(1).orEmpty()
        )

        val table = doc.selectFirst("table#dataList")
            ?: doc.select("table").maxByOrNull { it.select("tr").size }

        val items = mutableListOf<CampusScoreItem>()
        if (table != null) {
            val rows = table.select("tr")
            for (i in 1 until rows.size) {
                val cols = rows[i].select("td").map { cleanText(it.text()) }
                if (cols.size < 6) continue
                items += CampusScoreItem(
                    serialNo = cols.getOrElse(0) { "" },
                    semester = cols.getOrElse(1) { "" },
                    courseCode = cols.getOrElse(2) { "" },
                    courseName = cols.getOrElse(3) { "" },
                    groupName = cols.getOrElse(4) { "" },
                    score = cols.getOrElse(5) { "" },
                    scoreMark = cols.getOrElse(6) { "" },
                    credit = cols.getOrElse(7) { "" },
                    period = cols.getOrElse(8) { "" },
                    gradePoint = cols.getOrElse(9) { "" },
                    retakeSemester = cols.getOrElse(10) { "" },
                    accessMethod = cols.getOrElse(11) { "" },
                    examNature = cols.getOrElse(12) { "" },
                    courseType = cols.getOrElse(13) { "" },
                    courseNature = cols.getOrElse(14) { "" },
                    courseCategory = cols.getOrElse(15) { "" }
                )
            }
        }

        return CampusScoreData(
            summary = summary,
            items = items.reversed(),
            semesterOptions = semesterOptions,
            fetchedAt = System.currentTimeMillis()
        )
    }

    fun groupAndComputeScores(items: List<CampusScoreItem>): List<SemesterScoreGroup> {
        if (items.isEmpty()) return emptyList()
        val grouped = linkedMapOf<String, MutableList<CampusScoreItem>>()
        items.forEach { item ->
            val key = item.semester.ifBlank { "未知学期" }
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }
        return grouped.entries
            .sortedByDescending { it.key }
            .map { (semester, list) ->
                var scoreSum = 0.0
                var validCount = 0
                var weightedSum = 0.0
                var creditSum = 0.0
                var allCredits = 0.0

                list.forEach { item ->
                    val credit = item.numericCredit
                    allCredits += credit
                    val score = item.numericScore
                    if (score != null && score >= 60.0) {
                        validCount++
                        scoreSum += score
                        if (credit > 0.0) {
                            weightedSum += score * credit
                            creditSum += credit
                        }
                    }
                }
                SemesterScoreGroup(
                    semester = semester,
                    items = list,
                    arithmeticAvg = if (validCount > 0) scoreSum / validCount else null,
                    weightedAvg = if (creditSum > 0.0) weightedSum / creditSum else null,
                    totalCredits = allCredits
                )
            }
    }

    fun parseProfileBrief(html: String, isTeacher: Boolean = false): CampusProfileBrief {
        val doc = Jsoup.parse(html)
        val text = doc.text().replace("\u00A0", " ")
        if (isTeacher) {
            val name = Regex("""姓名[:：]\s*(\S+)""").find(text)?.groupValues?.getOrNull(1).orEmpty()
            val college = Regex("""所属单位[:：]\s*(\S+)""").find(text)?.groupValues?.getOrNull(1).orEmpty()
            return CampusProfileBrief(name = name, college = college)
        }
        val college = Regex("""院系[:：]\s*([^\s]+)""").find(text)?.groupValues?.getOrNull(1).orEmpty()
        val className = Regex("""班级[:：]\s*([^\s]+)""").find(text)?.groupValues?.getOrNull(1).orEmpty()
        var name = ""
        val tds = doc.select("td")
        for (i in 0 until tds.size - 1) {
            val label = cleanText(tds[i].text())
            if (label == "姓名" || label == "姓名：") {
                name = cleanText(tds[i + 1].text())
                break
            }
        }
        return CampusProfileBrief(name = name, college = college, className = className)
    }

    fun currentWeekNumber(calendar: CampusCalendarData, today: LocalDate = LocalDate.now()): Int? {
        val todayStr = today.toString()
        calendar.weeks.firstOrNull { todayStr in it.dates }?.let { return it.weekNumber }
        if (calendar.firstMondayEpochMs <= 0L) return null
        val start = java.time.Instant.ofEpochMilli(calendar.firstMondayEpochMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        val diffDays = ChronoUnit.DAYS.between(start, today)
        if (diffDays < 0) return null
        val week = (diffDays / 7).toInt() + 1
        return week.takeIf { it <= (calendar.weeks.size.coerceAtLeast(20)) }
    }

    fun parseClassroomOptions(html: String, buildings: List<CampusOption>): CampusClassroomOptions {
        val doc = Jsoup.parse(html)
        val semester = doc.selectFirst("input[name=xnxqh]")?.attr("value").orEmpty()
            .ifBlank { Regex("""name="xnxqh"\s+value\s*=\s*"([^"]+)"""").find(html)?.groupValues?.getOrNull(1).orEmpty() }
        val timeModels = parseSelectOptions(doc, "select[name=kbjcmsid], select#kbjcmsid")
        val classroomTypes = parseSelectOptions(doc, "select[name=jslx], select#jslx")
        return CampusClassroomOptions(
            semester = semester,
            timeModels = timeModels,
            buildings = buildings,
            classroomTypes = classroomTypes
        )
    }

    fun parseClassroomAjaxOptions(rawJson: String): List<CampusOption> {
        return runCatching {
            AppJson.parseToJsonElement(rawJson).jsonArray.mapNotNull { elem ->
                val obj = elem.asObjOrNull() ?: return@mapNotNull null
                val label = obj.str("dmmc").orEmpty().trim()
                val value = obj.str("dm").orEmpty().trim()
                if (label.isBlank() && value.isBlank()) null else CampusOption(name = label, value = value)
            }
        }.getOrDefault(emptyList())
    }

    fun parseClassrooms(html: String, config: CampusSchoolConfig): List<CampusClassroomRow> {
        val doc = Jsoup.parse(html)
        val rows = mutableListOf<CampusClassroomRow>()
        val serialCodes = listOf("0102", "0304", "0506", "0708", "0910", "111213")

        for (tr in doc.select("table tr")) {
            val slotTds = tr.select("td[onclick*=showJc1]")
            if (slotTds.isEmpty()) continue
            val firstTd = tr.selectFirst("td") ?: continue
            val rawName = cleanText(firstTd.text())
            if (rawName.isBlank()) continue

            val name = Regex("""^(.*?)\(\d+/\d+\)""").find(rawName)?.groupValues?.getOrNull(1)?.trim()
                ?.ifBlank { rawName } ?: rawName
            val capacity = Regex("""\((\d+)/\d+\)""").find(rawName)?.groupValues?.getOrNull(1).orEmpty()
            val code = tr.selectFirst("input[jsbh]")?.attr("jsbh")
                ?: tr.selectFirst("[jsbh]")?.attr("jsbh")
                ?: tr.selectFirst("input[name=jsids]")?.attr("value").orEmpty()

            val slots = slotTds.mapIndexed { idx, td ->
                val dayIdx = (idx / 6).coerceIn(0, 6)
                val slotIdx = idx % 6
                val slotTime = config.slots.getOrNull(slotIdx)
                val serialValue = "${dayIdx + 1}${serialCodes.getOrElse(slotIdx) { "" }}"
                ClassroomSlotStatus(
                    dayOfWeek = dayIdx + 1,
                    slotIndex = slotIdx,
                    content = cleanText(td.text()),
                    classroomCode = code,
                    serialValue = serialValue,
                    startAt = slotTime?.startAt.orEmpty(),
                    endAt = slotTime?.endAt.orEmpty()
                )
            }
            rows += CampusClassroomRow(
                classroomName = name,
                capacity = capacity,
                classroomCode = code,
                slots = slots
            )
        }
        return rows
    }

    fun parseClassroomDetail(html: String): List<List<Pair<String, String>>> {
        val doc = Jsoup.parse(html)
        val events = mutableListOf<List<Pair<String, String>>>()
        for (table in doc.select("table")) {
            val tds = table.select("td")
            if (tds.size < 3) continue
            val pairs = mutableListOf<Pair<String, String>>()
            var i = 0
            while (i + 2 < tds.size) {
                val label = cleanText(tds[i].text())
                val value = cleanText(tds[i + 2].text())
                if (label.isNotBlank() || value.isNotBlank()) {
                    pairs += (label to value)
                }
                i += 3
            }
            if (pairs.isNotEmpty()) events += pairs
        }
        return events
    }

    fun parseTrainingPlan(html: String): CampusTrainingPlanData {
        val doc = Jsoup.parse(html)
        val title = cleanText(doc.selectFirst("caption")?.text().orEmpty()).ifBlank { "个人培养方案" }
        val target = doc.select("td").let { tds ->
            val idx = tds.indexOfFirst { it.text().contains("培养目标") }
            if (idx >= 0 && idx + 1 < tds.size) cleanText(tds[idx + 1].text()) else ""
        }

        val groups = mutableListOf<TrainingPlanGroup>()
        var currentGroupTitle = ""
        var currentDue = ""
        var currentEarned = ""
        var currentCourses = mutableListOf<TrainingPlanCourse>()
        var totalCredits = 0.0

        val mainTable = doc.select("table").maxByOrNull { it.select("tr").size }
        if (mainTable != null) {
            for (tr in mainTable.select("tr")) {
                val rowText = cleanText(tr.text())
                if (rowText.isBlank() || rowText.contains("课程编号") || rowText.startsWith("总计")) continue
                if (rowText.contains("小计")) {
                    if (currentGroupTitle.isNotBlank() || currentCourses.isNotEmpty()) {
                        groups += TrainingPlanGroup(
                            title = currentGroupTitle.ifBlank { "课程模块" },
                            dueCredits = currentDue,
                            earnedCredits = currentEarned,
                            courses = currentCourses.toList()
                        )
                        currentGroupTitle = ""
                        currentDue = ""
                        currentEarned = ""
                        currentCourses = mutableListOf()
                    }
                    continue
                }

                val tds = tr.select("td").toMutableList()
                val firstTd = tds.firstOrNull()
                if (firstTd != null && (firstTd.hasAttr("rowspan") || firstTd.text().contains("应修"))) {
                    val headerText = cleanText(firstTd.text())
                    currentGroupTitle = headerText.substringBefore("(").substringBefore("（").trim()
                    currentDue = Regex("""应修\s*([\d.]+)""").find(headerText)?.groupValues?.getOrNull(1).orEmpty()
                    currentEarned = Regex("""已修\s*([\d.]+)""").find(headerText)?.groupValues?.getOrNull(1).orEmpty()
                    tds.removeAt(0)
                }

                if (tds.size < 8) continue
                val courseCode = cleanText(tds.getOrNull(1)?.text().orEmpty())
                val courseName = cleanText(tds.getOrNull(2)?.text().orEmpty())
                if (courseName.isBlank()) continue

                val completionRaw = cleanText(tds.getOrNull(3)?.text().orEmpty())
                val status = completionRaw.substringBefore("(").substringBefore("（").trim()
                val score = Regex("""[(\（]([^)\）]+)[)\）]""").find(completionRaw)?.groupValues?.getOrNull(1).orEmpty()
                val creditStr = cleanText(tds.getOrNull(6)?.text().orEmpty())
                totalCredits += creditStr.toDoubleOrNull() ?: 0.0

                currentCourses += TrainingPlanCourse(
                    courseCode = courseCode,
                    courseName = courseName,
                    status = status,
                    score = score,
                    courseNature = cleanText(tds.getOrNull(4)?.text().orEmpty()),
                    courseType = cleanText(tds.getOrNull(5)?.text().orEmpty()),
                    credit = creditStr,
                    totalHours = cleanText(tds.getOrNull(13)?.text().orEmpty()),
                    term = cleanText(tds.getOrNull(14)?.text().orEmpty())
                )
            }
            if (currentCourses.isNotEmpty()) {
                groups += TrainingPlanGroup(
                    title = currentGroupTitle.ifBlank { "课程模块" },
                    dueCredits = currentDue,
                    earnedCredits = currentEarned,
                    courses = currentCourses.toList()
                )
            }
        }

        return CampusTrainingPlanData(
            title = title,
            cultivateTarget = target,
            groups = groups,
            totalCredits = totalCredits,
            fetchedAt = System.currentTimeMillis()
        )
    }

    fun parsePublicScheduleOptions(html: String): Pair<List<CampusOption>, List<CampusOption>> {
        val doc = Jsoup.parse(html)
        val semesters = parseSelectOptions(doc, "select[name=xnxqh], select#xnxqh")
        val timeModels = parseSelectOptions(doc, "select[name=kbjcmsid], select#kbjcmsid")
        return semesters to timeModels
    }

    fun parsePublicSchedule(
        html: String,
        mode: String,
        config: CampusSchoolConfig
    ): List<PublicScheduleEntry> {
        val doc = Jsoup.parse(html)
        val entries = mutableListOf<PublicScheduleEntry>()

        for (tr in doc.select("table tr")) {
            val ownerTd = tr.selectFirst("td nobr") ?: continue
            val owner = cleanText(ownerTd.text())
            if (owner.isBlank()) continue

            val slotTds = tr.select("td").drop(1)
            if (slotTds.size < 6) continue

            slotTds.take(42).forEachIndexed { idx, td ->
                val dayIdx = (idx / 6).coerceIn(0, 6)
                val slotIdx = idx % 6
                val slotTime = config.slots.getOrNull(slotIdx)
                val blocks = td.select("div.kbcontent1").ifEmpty { listOf(td) }
                for (block in blocks) {
                    val lines = block.html()
                        .replace(Regex("(?i)<br\\s*/?>"), "\n")
                        .let { Jsoup.parse(it).text() }
                        .lines()
                        .map { cleanText(it) }
                        .filter { it.isNotBlank() }
                    if (lines.isEmpty()) continue

                    val weekLineIdx = lines.indexOfFirst { it.contains("周") }
                    val weeksText = if (weekLineIdx >= 0) {
                        Regex("""\(([^)]*周[^)]*)\)""").find(lines[weekLineIdx])?.groupValues?.getOrNull(1)
                            ?: lines[weekLineIdx]
                    } else {
                        ""
                    }
                    val place = if (weekLineIdx >= 0 && weekLineIdx + 1 < lines.size) lines[weekLineIdx + 1] else ""
                    val teacherFromWeekLine = if (weekLineIdx >= 0) {
                        lines[weekLineIdx].substringBefore("(").trim()
                    } else {
                        ""
                    }
                    val courseName = normalizeCourseName(lines.first())
                    val teacher = when (mode) {
                        "teacher" -> owner
                        else -> teacherFromWeekLine.ifBlank { lines.getOrNull(1).orEmpty() }
                    }
                    val className = when (mode) {
                        "class" -> owner
                        "lesson" -> lines.firstOrNull { it.contains("班") }.orEmpty()
                        else -> ""
                    }

                    entries += PublicScheduleEntry(
                        ownerTitle = owner,
                        courseName = if (mode == "lesson") owner else courseName,
                        teacher = teacher,
                        className = className,
                        weeksText = weeksText,
                        place = place,
                        dayOfWeek = dayIdx + 1,
                        slotIndex = slotIdx,
                        startAt = slotTime?.startAt.orEmpty(),
                        endAt = slotTime?.endAt.orEmpty()
                    )
                }
            }
        }
        return entries
    }

    fun parseEvaluateSemesters(html: String): List<EvaluateSemesterBatch> {
        val doc = Jsoup.parse(html)
        val result = mutableListOf<EvaluateSemesterBatch>()
        for (tr in doc.select("table tr")) {
            val tds = tr.select("td")
            if (tds.size < 7) continue
            val link = tds[6].selectFirst("a[href]")?.attr("href").orEmpty()
            val semester = cleanText(tds[1].text())
            if (semester.isBlank()) continue
            result += EvaluateSemesterBatch(
                semester = semester,
                category = cleanText(tds[2].text()),
                batchName = cleanText(tds[3].text()),
                startAt = cleanText(tds[4].text()),
                endAt = cleanText(tds[5].text()),
                url = link
            )
        }
        return result
    }

    fun parseEvaluateCourses(html: String): List<EvaluateCourseItem> {
        val doc = Jsoup.parse(html)
        val result = mutableListOf<EvaluateCourseItem>()
        for (tr in doc.select("table tr")) {
            val tds = tr.select("td")
            if (tds.size < 9) continue
            val courseName = cleanText(tds[2].text())
            if (courseName.isBlank()) continue
            val link = tds[8].selectFirst("a[href]")?.attr("href").orEmpty()
            result += EvaluateCourseItem(
                courseCode = cleanText(tds[1].text()),
                courseName = courseName,
                teacher = cleanText(tds[3].text()),
                evaluateType = cleanText(tds[4].text()),
                score = cleanText(tds[5].text()),
                evaluated = cleanText(tds[6].text()),
                submitted = cleanText(tds[7].text()),
                url = link
            )
        }
        return result
    }

    private fun parseSelectOptions(doc: Document, cssQuery: String): List<CampusOption> {
        val select = doc.selectFirst(cssQuery) ?: return emptyList()
        return select.select("option").map { opt ->
            CampusOption(
                name = cleanText(opt.text()),
                value = opt.attr("value").trim(),
                selected = opt.hasAttr("selected")
            )
        }
    }

    private fun parseChineseDate(raw: String): String? {
        val m = DATE_ZH_REGEX.find(raw) ?: return null
        val y = m.groupValues[1].toIntOrNull() ?: return null
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        val d = m.groupValues[3].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(y, mo, d).toString() }.getOrNull()
    }

    private fun cleanText(raw: String): String =
        raw.replace("\u00A0", " ")
            .replace("&nbsp;", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
