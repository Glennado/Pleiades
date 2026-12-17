package com.dormsign.app.core.signer

import com.dormsign.app.core.protocol.SignType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class SignDetailInfo(
    val activeId: Long,
    val signType: SignType,
    val title: String = "",
    val classId: Int = 0,
    val courseId: Long = 0L,
    val isPhotoRequired: Boolean = false,
    val isFaceRequired: Boolean = false,
    val isPositionRequired: Boolean = false,
    val isCaptchaRequired: Boolean = false,
    val isDynamicQrCode: Boolean = false,
    val teacherLat: Double? = null,
    val teacherLng: Double? = null,
    val locationRange: Int? = null,
    val numberCount: Int = 4,
    val signOutId: Long? = null,
    val signOutPublishTime: Long? = null,
    val startTime: Long? = null,
    val endTime: Long? = null,
    val attendNum: Int? = null,
    val releaseNum: Int? = null,
    val status: Int? = null
) {
    val hasTeacherFence: Boolean
        get() = teacherLat != null && teacherLng != null && teacherLat != 0.0 && teacherLng != 0.0
}

data class SignLocationParam(
    val latitude: Double,
    val longitude: Double,
    val address: String,
    val isTightened: Boolean = false
)

data class QrCodePayload(
    val activeId: Long?,
    val code: String?,
    val enc: String?
) {
    companion object {
        private const val SIGNIN_PREFIX = "SIGNIN:"

        fun parse(rawValue: String): QrCodePayload? {
            if (rawValue.startsWith(SIGNIN_PREFIX)) {
                val params = rawValue.removePrefix(SIGNIN_PREFIX)
                    .substringBefore("-")
                    .split("&")
                    .mapNotNull { pair ->
                        val k = pair.substringBefore("=", "").trim().lowercase()
                        val v = pair.substringAfter("=", "").trim()
                        if (k.isBlank() || v.isBlank()) null else k to v
                    }.toMap()
                val enc = params["enc"]
                val code = params["code"] ?: params["c"]
                if (enc.isNullOrBlank() && code.isNullOrBlank()) return null
                return QrCodePayload(
                    activeId = params["aid"]?.toLongOrNull() ?: params["id"]?.toLongOrNull(),
                    code = code,
                    enc = enc
                )
            }
            val url = rawValue.toHttpUrlOrNull() ?: return null
            val enc = url.queryParameter("enc")?.takeIf { it.isNotBlank() } ?: return null
            return QrCodePayload(
                activeId = url.queryParameter("id")?.toLongOrNull() ?: url.queryParameter("aid")?.toLongOrNull(),
                code = url.queryParameter("c")?.takeIf { it.isNotBlank() },
                enc = enc
            )
        }
    }
}

data class SignRequestParams(
    val location: SignLocationParam? = null,
    val photoObjectId: String? = null,
    val gestureCode: String? = null,
    val passwordCode: String? = null,
    val qrPayload: QrCodePayload? = null,
    val faceObjectId: String? = null
)

enum class SignOutcomeStatus {
    SUCCESS,
    ALREADY_SIGNED,
    EXPIRED,
    QR_EXPIRED,
    WRONG_POSITION,
    FAILED
}

data class SingleSignOutcome(
    val accountPhone: String,
    val accountName: String,
    val status: SignOutcomeStatus,
    val message: String
) {
    val isOk: Boolean get() = status == SignOutcomeStatus.SUCCESS || status == SignOutcomeStatus.ALREADY_SIGNED
}
