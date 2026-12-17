package com.dormsign.app.service

import android.content.Context
import com.dormsign.app.core.protocol.ChaoxingClientManager
import com.dormsign.app.core.protocol.SignActivityInfo
import com.dormsign.app.core.protocol.SignType
import com.dormsign.app.core.signer.SignDetailInfo
import com.dormsign.app.core.signer.SignEngine
import com.dormsign.app.core.signer.SignLocationParam
import com.dormsign.app.core.signer.SignRequestParams
import com.dormsign.app.data.AppStore

class AutoSignCoordinator(
    private val context: Context,
    private val store: AppStore,
    private val clientManager: ChaoxingClientManager,
    private val signEngine: SignEngine
) {
    suspend fun handleDiscoveredSign(activity: SignActivityInfo, forceExecute: Boolean = false) {
        val state = store.current
        val key = "${activity.activeId}"
        if (!forceExecute && key in state.autoSignedActivityIds) return

        val primarySession = clientManager.getPrimarySession() ?: return
        val detail = runCatching {
            signEngine.fetchSignDetail(primarySession, activity.activeId)
        }.getOrElse {
            NotificationHelper.notifyNewSign(
                context,
                activity,
                canQuickSign = false,
                hint = "点击打开页面手动查看"
            )
            return
        }

        val resolvedActivity = activity.copy(
            signType = detail.signType,
            classId = if (activity.classId > 0) activity.classId else detail.classId,
            courseId = if (activity.courseId > 0L) activity.courseId else detail.courseId
        )

        val courseRule = state.courseRules[resolvedActivity.classId]
        val courseAutoEnabled = courseRule?.autoSignEnabled ?: true
        val resolvedLocation = resolveAutoLocation(resolvedActivity.classId, detail)
        val autoGestureCode = if (detail.signType == SignType.GESTURE) {
            signEngine.fetchGestureCodeFromWeixin(primarySession, resolvedActivity.activeId)
        } else {
            null
        }

        val canAutoComplete = when (detail.signType) {
            SignType.CLICK_OR_PHOTO -> !detail.isPhotoRequired
            SignType.GESTURE -> !autoGestureCode.isNullOrBlank() && (!detail.isPositionRequired || resolvedLocation != null)
            SignType.LOCATION -> resolvedLocation != null
            SignType.QRCODE, SignType.PASSWORD, SignType.UNKNOWN -> false
        }

        val shouldExecuteNow = forceExecute || (state.monitorSettings.enableAutoSign && courseAutoEnabled && canAutoComplete)

        store.update { data ->
            data.copy(autoSignedActivityIds = (data.autoSignedActivityIds + key).toList().takeLast(200).toSet())
        }

        if (!shouldExecuteNow) {
            val hint = when {
                detail.signType == SignType.QRCODE -> "需现场扫二维码，点此进入扫码"
                detail.signType == SignType.PASSWORD -> "需输入签到码，点此输入"
                detail.isPhotoRequired -> "需拍照/选图签到，点此处理"
                detail.signType == SignType.LOCATION && resolvedLocation == null -> "未配置常用教室坐标，点此选择"
                else -> "点击通知一键为全寝室签到"
            }
            NotificationHelper.notifyNewSign(
                context = context,
                activity = resolvedActivity,
                canQuickSign = canAutoComplete,
                hint = hint
            )
            return
        }

        val targetAccounts = state.accounts.filter { it.isAutoSignEnabled }.ifEmpty {
            listOfNotNull(state.primaryAccount)
        }
        val outcomes = signEngine.signForBatch(
            accounts = targetAccounts,
            activity = resolvedActivity,
            detail = detail,
            paramsForAccount = { _, _ ->
                SignRequestParams(
                    location = resolvedLocation,
                    gestureCode = autoGestureCode,
                    faceObjectId = null
                )
            }
        )

        val okCount = outcomes.count { it.isOk }
        val summary = outcomes.joinToString("\n") { "${it.accountName}: ${it.message}" }
        NotificationHelper.notifySignResult(
            context = context,
            title = "${resolvedActivity.courseName} 签到完成 ($okCount/${outcomes.size})",
            summary = summary,
            notifId = (3000 + (resolvedActivity.activeId % 50000)).toInt()
        )
    }

    fun resolveAutoLocation(classId: Int, detail: SignDetailInfo): SignLocationParam? {
        val state = store.current
        if (detail.hasTeacherFence) {
            val matchedRoom = state.courseRules[classId]?.defaultClassroomId
                ?.let { id -> state.classrooms.firstOrNull { it.id == id } }
            return SignLocationParam(
                latitude = detail.teacherLat!!,
                longitude = detail.teacherLng!!,
                address = matchedRoom?.address?.ifBlank { "教室签到点" } ?: "教室签到点"
            )
        }
        val boundRoomId = state.courseRules[classId]?.defaultClassroomId
        val room = boundRoomId?.let { id -> state.classrooms.firstOrNull { it.id == id } }
            ?: state.classrooms.firstOrNull()
            ?: return null
        return SignLocationParam(
            latitude = room.latitude,
            longitude = room.longitude,
            address = room.address.ifBlank { room.name }
        )
    }
}
