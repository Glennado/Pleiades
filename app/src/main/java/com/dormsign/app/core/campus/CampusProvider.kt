package com.dormsign.app.core.campus

import com.dormsign.app.data.CampusCalendarData
import com.dormsign.app.data.CampusCourseTableData
import com.dormsign.app.data.CampusOption
import com.dormsign.app.data.CampusSchoolConfig
import com.dormsign.app.data.CampusScoreData

open class CampusException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class CasLoginChallenge(
    val salt: String,
    val execution: String
)

class CampusCaptchaRequiredException(
    val captchaImageBytes: ByteArray,
    val challenge: CasLoginChallenge,
    message: String = "需要输入图形验证码"
) : CampusException(message)

data class CampusProfileBrief(
    val name: String = "",
    val college: String = "",
    val className: String = ""
)

data class CampusScoreQueryOptions(
    val semesters: List<CampusOption> = emptyList(),
    val natures: List<CampusOption> = emptyList(),
    val showModes: List<CampusOption> = emptyList()
)

interface CampusProvider {
    val config: CampusSchoolConfig

    suspend fun login(
        usercode: String,
        plainPassword: String,
        captcha: String = "",
        existingChallenge: CasLoginChallenge? = null
    ): CampusProfileBrief

    suspend fun fetchCourseTable(semester: String = "", week: String = ""): CampusCourseTableData

    suspend fun fetchCalendar(semester: String = ""): CampusCalendarData

    suspend fun fetchScores(
        semester: String = "",
        nature: String = "",
        courseName: String = "",
        showMode: String = "all"
    ): CampusScoreData

    suspend fun fetchScoreOptions(): CampusScoreQueryOptions
}
