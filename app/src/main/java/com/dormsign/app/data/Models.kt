package com.dormsign.app.data

import kotlinx.serialization.Serializable

@Serializable
data class StoredCookie(
    val host: String,
    val name: String,
    val value: String
)

@Serializable
data class SchoolOption(
    val fid: Int,
    val name: String
)

@Serializable
data class DormAccount(
    val phone: String,
    val encryptedPassword: String,
    val name: String = "",
    val uid: Int = 0,
    val puid: Int = 0,
    val fid: Int = 0,
    val imPassword: String = "",
    val clientId: String? = null,
    val cookies: List<StoredCookie> = emptyList(),
    val deviceCode: String = "",
    val uniqueId: String = "",
    val deviceModel: String = "",
    val faceObjectId: String? = null,
    val localFacePaths: List<String> = emptyList(),
    val nextFaceIndex: Int = 0,
    val isPrimary: Boolean = false,
    val isAutoSignEnabled: Boolean = true,
    val schools: List<SchoolOption> = emptyList()
)

@Serializable
data class SavedClassroom(
    val id: String,
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double
)

@Serializable
data class CourseRule(
    val classId: Int,
    val courseId: Long,
    val courseName: String = "",
    val defaultClassroomId: String? = null,
    val autoSignEnabled: Boolean = true
)

@Serializable
data class LessonItem(
    val courseId: Long,
    val classId: Int,
    val courseName: String,
    val teacherName: String = "",
    val location: String = "",
    val dayOfWeek: Int,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val weeks: String = ""
)

@Serializable
data class LessonSchedule(
    val firstWeekDate: Long = 0L,
    val lastFetchTime: Long = 0L,
    val lessons: List<LessonItem> = emptyList()
)

@Serializable
enum class DeadlineType {
    WORK,
    EXAM,
    QUIZ,
    BOOK_DUE
}

@Serializable
data class DeadlineItem(
    val id: String,
    val type: DeadlineType,
    val title: String,
    val courseName: String,
    val courseId: Long = 0L,
    val classId: Int = 0,
    val deadlineMillis: Long? = null,
    val deadlineText: String = "",
    val statusText: String = "",
    val isCompleted: Boolean = false,
    val detailUrl: String = "",
    val accountPhone: String = "",
    val isIgnored: Boolean = false
)

@Serializable
data class MonitorSettings(
    val isMonitorRunning: Boolean = false,
    val enableImMonitor: Boolean = false,
    val enableLessonPolling: Boolean = true,
    val enableAutoSign: Boolean = true,
    val pollIntervalSeconds: Int = 20,
    val enableDeadlineSync: Boolean = true,
    val deadlineSyncIntervalHours: Int = 3,
    val remindBeforeHours: List<Int> = listOf(24, 6, 1)
)

@Serializable
data class SignLogEntry(
    val id: String,
    val timestamp: Long,
    val courseName: String,
    val signTypeName: String,
    val accountName: String,
    val isSuccess: Boolean,
    val message: String
)

@Serializable
enum class AppThemeStyle {
    MONOCHROME_LINE,
    DYNAMIC_COLOR
}

@Serializable
enum class AppDarkMode {
    SYSTEM,
    LIGHT,
    DARK
}

const val CURRENT_DISCLAIMER_VERSION = 1

@Serializable
data class AppStateData(
    val accounts: List<DormAccount> = emptyList(),
    val classrooms: List<SavedClassroom> = emptyList(),
    val courseRules: Map<Int, CourseRule> = emptyMap(),
    val pinnedClassIds: List<Int> = emptyList(),
    val lessonSchedule: LessonSchedule = LessonSchedule(),
    val deadlines: List<DeadlineItem> = emptyList(),
    val lastDeadlineSyncTime: Long = 0L,
    val remindedDeadlineKeys: Set<String> = emptySet(),
    val autoSignedActivityIds: Set<String> = emptySet(),
    val monitorSettings: MonitorSettings = MonitorSettings(),
    val signLogs: List<SignLogEntry> = emptyList(),
    val campusAccount: CampusAccount? = null,
    val campusCache: CampusCacheData = CampusCacheData(),
    val themeStyle: AppThemeStyle = AppThemeStyle.MONOCHROME_LINE,
    val darkMode: AppDarkMode = AppDarkMode.SYSTEM,
    val disclaimerAcceptedVersion: Int = 0
) {
    val primaryAccount: DormAccount?
        get() = accounts.firstOrNull { it.isPrimary } ?: accounts.firstOrNull()

    val roommates: List<DormAccount>
        get() {
            val primaryPhone = primaryAccount?.phone
            return accounts.filter { it.phone != primaryPhone }
        }
}
