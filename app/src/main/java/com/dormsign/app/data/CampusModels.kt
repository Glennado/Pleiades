package com.dormsign.app.data

import kotlinx.serialization.Serializable

@Serializable
data class CampusSlotTime(
    val slotIndex: Int,
    val label: String,
    val startAt: String,
    val endAt: String
)

@Serializable
data class CampusSchoolConfig(
    val schoolId: String,
    val displayName: String,
    val authServerUrl: String,
    val edusysUrl: String,
    val edusysSsoServiceUrl: String,
    val libspUrl: String,
    val libspGroupCode: String,
    val slots: List<CampusSlotTime>
) {
    companion object {
        val TJUSTB = CampusSchoolConfig(
            schoolId = "tjustb",
            displayName = "北京科技大学天津学院",
            authServerUrl = "https://authserver.tjustb.cn",
            edusysUrl = "https://jw.tjustb.cn",
            edusysSsoServiceUrl = "https://jw.tjustb.cn/jsxsd/sso.jsp",
            libspUrl = "https://findtjustb.libsp.cn",
            libspGroupCode = "200960",
            slots = listOf(
                CampusSlotTime(0, "1-2节", "08:00", "09:35"),
                CampusSlotTime(1, "3-4节", "09:55", "11:30"),
                CampusSlotTime(2, "5-6节", "13:10", "14:45"),
                CampusSlotTime(3, "7-8节", "15:00", "16:35"),
                CampusSlotTime(4, "9-10节", "16:50", "18:25"),
                CampusSlotTime(5, "11-13节", "19:10", "21:35")
            )
        )
    }
}

@Serializable
data class CampusAccount(
    val usercode: String,
    val encryptedPassword: String,
    val schoolId: String = CampusSchoolConfig.TJUSTB.schoolId,
    val studentName: String = "",
    val college: String = "",
    val className: String = "",
    val casCookies: List<StoredCookie> = emptyList(),
    val edusysCookies: List<StoredCookie> = emptyList(),
    val libspJwt: String = "",
    val lastLoginTime: Long = 0L
) {
    val isTeacher: Boolean
        get() = usercode.length < 8 || usercode.startsWith("T", ignoreCase = true)
}

@Serializable
data class CampusOption(
    val name: String,
    val value: String,
    val selected: Boolean = false
)

@Serializable
data class CampusCourseCell(
    val courseName: String,
    val teacher: String = "",
    val weeksText: String = "",
    val weeks: List<Int> = emptyList(),
    val sectionText: String = "",
    val place: String = "",
    val dayOfWeek: Int,
    val slotIndex: Int,
    val startAt: String = "",
    val endAt: String = ""
)

@Serializable
data class CampusCourseTableData(
    val semester: String = "",
    val weekFilter: String = "",
    val cells: List<CampusCourseCell> = emptyList(),
    val semesterOptions: List<CampusOption> = emptyList(),
    val weekOptions: List<CampusOption> = emptyList(),
    val tips: String = "",
    val fetchedAt: Long = 0L
)

@Serializable
data class CampusCalendarWeek(
    val weekNumber: Int,
    val title: String,
    val dates: List<String> = emptyList(),
    val remark: String = ""
)

@Serializable
data class CampusCalendarData(
    val title: String = "",
    val semester: String = "",
    val firstMondayEpochMs: Long = 0L,
    val weeks: List<CampusCalendarWeek> = emptyList(),
    val semesterOptions: List<CampusOption> = emptyList(),
    val tips: String = "",
    val fetchedAt: Long = 0L
)

@Serializable
data class CampusScoreItem(
    val serialNo: String = "",
    val semester: String = "",
    val courseCode: String = "",
    val courseName: String = "",
    val groupName: String = "",
    val score: String = "",
    val scoreMark: String = "",
    val credit: String = "",
    val period: String = "",
    val gradePoint: String = "",
    val retakeSemester: String = "",
    val accessMethod: String = "",
    val examNature: String = "",
    val courseType: String = "",
    val courseNature: String = "",
    val courseCategory: String = ""
) {
    val numericScore: Double?
        get() = score.trim().toDoubleOrNull()

    val numericCredit: Double
        get() = credit.trim().toDoubleOrNull() ?: 0.0

    val needsEvaluation: Boolean
        get() = score.contains("评教")
}

@Serializable
data class CampusScoreSummary(
    val courseCount: String = "",
    val totalCredits: String = "",
    val officialGpa: String = "",
    val officialAvgScore: String = ""
)

@Serializable
data class CampusScoreData(
    val summary: CampusScoreSummary = CampusScoreSummary(),
    val items: List<CampusScoreItem> = emptyList(),
    val semesterOptions: List<CampusOption> = emptyList(),
    val fetchedAt: Long = 0L
)

@Serializable
data class LibraryBookSummary(
    val recordId: String,
    val title: String,
    val author: String = "",
    val publisher: String = "",
    val publishYear: String = "",
    val isbn: String = "",
    val callNo: String = "",
    val extraBadge: String = ""
)

@Serializable
data class LibraryCollectionItem(
    val processType: String = "",
    val circAttrLabel: String = "",
    val locationName: String = "",
    val callNo: String = "",
    val barcode: String = "",
    val inDate: String = "",
    val dueDate: String = ""
)

@Serializable
data class LibraryBookDetail(
    val recordId: String,
    val title: String,
    val fields: List<Pair<String, String>> = emptyList(),
    val collections: List<LibraryCollectionItem> = emptyList(),
    val totalCollections: Int = 0
)

@Serializable
data class LibraryLoanItem(
    val loanId: String = "",
    val recordId: String = "",
    val title: String,
    val author: String = "",
    val loanDate: String = "",
    val dueDate: String = "",
    val returnDate: String = "",
    val locationName: String = "",
    val callNo: String = "",
    val barcode: String = "",
    val renewCount: Int = 0
)

@Serializable
data class ClassroomSlotStatus(
    val dayOfWeek: Int,
    val slotIndex: Int,
    val content: String = "",
    val classroomCode: String = "",
    val serialValue: String = "",
    val startAt: String = "",
    val endAt: String = ""
) {
    val isFree: Boolean
        get() = content.isBlank()
}

@Serializable
data class CampusClassroomRow(
    val classroomName: String,
    val capacity: String = "",
    val classroomCode: String = "",
    val slots: List<ClassroomSlotStatus> = emptyList()
)

@Serializable
data class CampusClassroomOptions(
    val semester: String = "",
    val timeModels: List<CampusOption> = emptyList(),
    val buildings: List<CampusOption> = emptyList(),
    val classroomTypes: List<CampusOption> = emptyList()
)

@Serializable
data class TrainingPlanCourse(
    val courseCode: String = "",
    val courseName: String,
    val status: String = "",
    val score: String = "",
    val courseNature: String = "",
    val courseType: String = "",
    val credit: String = "",
    val totalHours: String = "",
    val term: String = ""
)

@Serializable
data class TrainingPlanGroup(
    val title: String,
    val dueCredits: String = "",
    val earnedCredits: String = "",
    val courses: List<TrainingPlanCourse> = emptyList()
)

@Serializable
data class CampusTrainingPlanData(
    val title: String = "",
    val cultivateTarget: String = "",
    val groups: List<TrainingPlanGroup> = emptyList(),
    val totalCredits: Double = 0.0,
    val fetchedAt: Long = 0L
)

@Serializable
data class PublicScheduleEntry(
    val ownerTitle: String,
    val courseName: String,
    val teacher: String = "",
    val className: String = "",
    val weeksText: String = "",
    val place: String = "",
    val dayOfWeek: Int,
    val slotIndex: Int,
    val startAt: String = "",
    val endAt: String = ""
)

@Serializable
data class EvaluateSemesterBatch(
    val semester: String,
    val category: String = "",
    val batchName: String = "",
    val startAt: String = "",
    val endAt: String = "",
    val url: String = ""
)

@Serializable
data class EvaluateCourseItem(
    val courseCode: String = "",
    val courseName: String,
    val teacher: String = "",
    val evaluateType: String = "",
    val score: String = "",
    val evaluated: String = "",
    val submitted: String = "",
    val url: String = ""
)

@Serializable
data class CampusAiConfig(
    val baseUrl: String = "https://api.deepseek.com/v1",
    val model: String = "deepseek-chat",
    val encryptedApiKey: String = ""
) {
    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() && model.isNotBlank() && encryptedApiKey.isNotBlank()
}

@Serializable
data class CampusCacheData(
    val courseTable: CampusCourseTableData = CampusCourseTableData(),
    val calendar: CampusCalendarData = CampusCalendarData(),
    val scores: CampusScoreData = CampusScoreData(),
    val loans: List<LibraryLoanItem> = emptyList(),
    val trainingPlan: CampusTrainingPlanData = CampusTrainingPlanData(),
    val aiConfig: CampusAiConfig = CampusAiConfig(),
    val lastAiScoreReport: String = ""
)
