package com.dormsign.app.core.signer

import android.content.Context
import com.dormsign.app.core.captcha.SliderCaptchaSolver
import com.dormsign.app.core.geo.CoordTransform
import com.dormsign.app.core.network.ChaoxingException
import com.dormsign.app.core.network.doubleVal
import com.dormsign.app.core.network.ensureOkBody
import com.dormsign.app.core.network.intVal
import com.dormsign.app.core.network.longVal
import com.dormsign.app.core.network.obj
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.core.network.str
import com.dormsign.app.core.network.toOriginSignHost
import com.dormsign.app.core.protocol.ChaoxingClientManager
import com.dormsign.app.core.protocol.ChaoxingSession
import com.dormsign.app.core.protocol.FaceAndCloudApi
import com.dormsign.app.core.protocol.FaceCheckException
import com.dormsign.app.core.protocol.SignActivityInfo
import com.dormsign.app.core.protocol.SignType
import com.dormsign.app.data.AppStore
import com.dormsign.app.data.DormAccount
import com.dormsign.app.data.SignLogEntry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.Locale
import java.util.UUID

class SignEngine(
    private val context: Context,
    private val clientManager: ChaoxingClientManager,
    private val captchaSolver: SliderCaptchaSolver,
    private val store: AppStore
) {
    companion object {
        private val URL_PRE_SIGN = "https://data-xxt.aichaoxing.com/newsign/preSign".toHttpUrl()
        private val URL_PRE_SIGN_OLD = "https://mobilelearn.chaoxing.com/sign/preStuSign".toHttpUrl()
        private val URL_SIGN_INFO = "https://mobilelearn.chaoxing.com/v2/apis/active/getPPTActiveInfo".toHttpUrl()
        private val URL_ANALYSIS = "https://mobilelearn.chaoxing.com/pptSign/analysis?vs=1&DB_STRATEGY=RANDOM".toHttpUrl()
        private val URL_ANALYSIS2 = "https://mobilelearn.chaoxing.com/pptSign/analysis2?DB_STRATEGY=RANDOM".toHttpUrl()
        private val URL_SIGN = "https://mobilelearn.chaoxing.com/pptSign/stuSignajax".toHttpUrl()
        private val URL_SIGN_OLD = "https://mobilelearn.chaoxing.com/sign/stuSignajax".toHttpUrl()
        private val URL_CHECK_CODE =
            "https://mobilelearn.chaoxing.com/widget/sign/pcStuSignController/checkSignCode".toHttpUrl()
        private val URL_WEIXIN_PRESIGN =
            "https://mobilewx.chaoxing.com/widget/weixin/sign/stuSignController/preSign".toHttpUrl()

        private val SIGNED_STATUSES = setOf(1, 2, 3, 9)
        private val PRIMARY_ATTEND_REGEX = """"primaryAttend"\s*:\s*\{[^{}]*?"status"\s*:\s*(\d+)""".toRegex()
        private val SIGN_STATUS_REGEX = """signstatus\s*=\s*(\d+)""".toRegex()
        private val ANALYSIS_CODE_REGEX = """code='\+'([a-f0-9]+)'""".toRegex()
        private val WEIXIN_SIGN_CODE_REGEX = """id="signCode"\s+value="([^"]+)""".toRegex()
    }

    suspend fun fetchSignDetail(session: ChaoxingSession, activeId: Long): SignDetailInfo =
        withContext(Dispatchers.IO) {
            val url = URL_SIGN_INFO.newBuilder()
                .addQueryParameter("activeId", activeId.toString())
                .build()
            val raw = session.newCall(Request.Builder().get().url(url).build()).execute().use {
                it.ensureOkBody()
            }
            val data = parseJsonObject(raw).obj("data")
                ?: throw ChaoxingException("获取签到详情失败")
            val otherId = data.str("otherId")
            val signOutPublish = data.longVal("signOutPublishTimeStamp")?.takeIf { it > 0L && it != 4999L }
            val rawStart = (data.longVal("starttime") ?: data.longVal("startTime"))?.takeIf { it > 0L }
            val rawEnd = (data.longVal("endTime") ?: data.longVal("endtime"))?.takeIf { it > 0L }
            val normalizedStart = rawStart?.let { if (it < 10_000_000_000L) it * 1000L else it }
            val normalizedEnd = rawEnd?.let { if (it < 10_000_000_000L) it * 1000L else it }
            SignDetailInfo(
                activeId = activeId,
                signType = SignType.fromOtherId(otherId),
                title = (data.str("nameOne") ?: data.str("name")).orEmpty(),
                classId = data.intVal("clazzid") ?: 0,
                courseId = data.longVal("courseId") ?: 0L,
                isPhotoRequired = data.intVal("ifphoto") == 1,
                isFaceRequired = data.intVal("openCheckFaceFlag") == 1,
                isPositionRequired = data.intVal("ifopenAddress") == 1,
                isCaptchaRequired = data.intVal("ifNeedVCode") == 1,
                isDynamicQrCode = data.intVal("ifrefreshewm") == 1,
                teacherLat = data.doubleVal("locationLatitude"),
                teacherLng = data.doubleVal("locationLongitude"),
                locationRange = data.intVal("locationRange"),
                numberCount = data.intVal("numberCount") ?: 4,
                signOutId = data.longVal("signOutId")?.takeIf { it > 0L },
                signOutPublishTime = signOutPublish,
                startTime = normalizedStart,
                endTime = normalizedEnd,
                attendNum = data.intVal("attendNum") ?: data.intVal("attendCount") ?: data.intVal("signCount"),
                releaseNum = data.intVal("releaseNum") ?: data.intVal("totalNum") ?: data.intVal("totalCount"),
                status = data.intVal("status")
            )
        }

    suspend fun fetchGestureCodeFromWeixin(session: ChaoxingSession, activeId: Long): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URL_WEIXIN_PRESIGN.newBuilder()
                    .addQueryParameter("activeId", activeId.toString())
                    .addQueryParameter("puid", session.puid.toString())
                    .build()
                val html = session.newCall(Request.Builder().get().url(url).build()).execute().use {
                    it.ensureOkBody()
                }
                WEIXIN_SIGN_CODE_REGEX.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            }.getOrNull()
        }

    suspend fun checkSignCode(session: ChaoxingSession, activeId: Long, code: String): Boolean =
        withContext(Dispatchers.IO) {
            val url = URL_CHECK_CODE.newBuilder()
                .addQueryParameter("activeId", activeId.toString())
                .addQueryParameter("signCode", code)
                .build()
            val raw = session.newCall(Request.Builder().get().url(url).build()).execute().use {
                it.ensureOkBody()
            }
            parseJsonObject(raw).intVal("result") == 1
        }

    suspend fun signForBatch(
        accounts: List<DormAccount>,
        activity: SignActivityInfo,
        detail: SignDetailInfo,
        paramsForAccount: suspend (DormAccount, ChaoxingSession) -> SignRequestParams,
        onAccountResult: (SingleSignOutcome) -> Unit = {}
    ): List<SingleSignOutcome> {
        val results = mutableListOf<SingleSignOutcome>()
        accounts.forEachIndexed { index, account ->
            if (index > 0) delay(280L)
            val session = clientManager.getSession(account.phone)
            val outcome = if (session == null) {
                SingleSignOutcome(account.phone, account.name, SignOutcomeStatus.FAILED, "未找到账号会话")
            } else {
                runCatching {
                    val params = paramsForAccount(account, session)
                    signSingleWithRetries(session, activity, detail, params)
                }.getOrElse { err ->
                    SingleSignOutcome(
                        account.phone,
                        account.name.ifBlank { account.phone },
                        SignOutcomeStatus.FAILED,
                        err.message ?: "签到异常"
                    )
                }
            }
            results += outcome
            store.appendLog(
                SignLogEntry(
                    id = UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    courseName = activity.courseName.ifBlank { activity.title },
                    signTypeName = detail.signType.displayName,
                    accountName = outcome.accountName,
                    isSuccess = outcome.isOk,
                    message = outcome.message
                )
            )
            onAccountResult(outcome)
            if (outcome.status == SignOutcomeStatus.QR_EXPIRED) {
                return results
            }
        }
        return results
    }

    suspend fun signSingleWithRetries(
        session: ChaoxingSession,
        activity: SignActivityInfo,
        detail: SignDetailInfo,
        params: SignRequestParams
    ): SingleSignOutcome = withContext(Dispatchers.IO) {
        var currentParams = params
        var rotatedDeviceOnce = false
        var tightenedLocationOnce = false
        var faceRetryCount = 0
        var signEnc2: String? = null
        var captchaValidate: String? = null

        val preStatus = preSign(session, activity)
        if (preStatus == PreSignState.EXPIRED) {
            return@withContext SingleSignOutcome(session.phone, session.name, SignOutcomeStatus.EXPIRED, "签到已截止")
        }
        if (preStatus == PreSignState.ALREADY_SIGNED) {
            return@withContext SingleSignOutcome(session.phone, session.name, SignOutcomeStatus.ALREADY_SIGNED, "已签到")
        }

        val referer = buildPreSignUrl(session, activity).toOriginSignHost().toString()
        if (detail.isCaptchaRequired) {
            captchaValidate = captchaSolver.autoSolve(session, referer)
        }

        if (detail.isFaceRequired) {
            if (currentParams.faceObjectId.isNullOrBlank()) {
                val freshFaceId = resolveFreshFaceObjectId(session, attemptOffset = 0)
                if (!freshFaceId.isNullOrBlank()) {
                    currentParams = currentParams.copy(faceObjectId = freshFaceId)
                } else {
                    return@withContext SingleSignOutcome(
                        session.phone,
                        session.name,
                        SignOutcomeStatus.FAILED,
                        "需要人脸校验，请在「寝室」为该账号添加人脸照片"
                    )
                }
            }
        } else {
            // 非人脸签到严禁携带 faceObjectId，避免无谓触发 check-face-result 加速防重风控
            currentParams = currentParams.copy(faceObjectId = null)
        }

        repeat(5) {
            val submit = executeSubmit(
                session = session,
                activity = activity,
                detail = detail,
                params = currentParams,
                signEnc2 = signEnc2,
                captchaValidate = captchaValidate,
                referer = referer
            )
            when (submit) {
                is SubmitReply.Success -> {
                    return@withContext SingleSignOutcome(session.phone, session.name, SignOutcomeStatus.SUCCESS, "签到成功")
                }

                is SubmitReply.AlreadySigned -> {
                    return@withContext SingleSignOutcome(session.phone, session.name, SignOutcomeStatus.ALREADY_SIGNED, "已签到过了")
                }

                is SubmitReply.Expired -> {
                    return@withContext SingleSignOutcome(session.phone, session.name, SignOutcomeStatus.EXPIRED, "签到已结束或迟到")
                }

                is SubmitReply.QrExpired -> {
                    return@withContext SingleSignOutcome(session.phone, session.name, SignOutcomeStatus.QR_EXPIRED, "二维码已过期，请重新扫码")
                }

                is SubmitReply.NeedCaptcha -> {
                    signEnc2 = submit.enc2 ?: signEnc2
                    val solved = captchaSolver.autoSolve(session, referer)
                    if (solved.isNullOrBlank()) {
                        return@withContext SingleSignOutcome(
                            session.phone,
                            session.name,
                            SignOutcomeStatus.FAILED,
                            "需要滑块验证，AI 自动识别未通过，请重试"
                        )
                    }
                    captchaValidate = solved
                }

                is SubmitReply.DuplicatedDevice -> {
                    if (rotatedDeviceOnce) {
                        return@withContext SingleSignOutcome(
                            session.phone,
                            session.name,
                            SignOutcomeStatus.FAILED,
                            "同一设备不允许重复签到"
                        )
                    }
                    rotatedDeviceOnce = true
                    clientManager.rotateDeviceCode(session.phone)
                }

                is SubmitReply.WrongPosition -> {
                    val loc = currentParams.location
                    if (!tightenedLocationOnce && loc != null) {
                        tightenedLocationOnce = true
                        currentParams = currentParams.copy(location = loc.copy(isTightened = true))
                    } else {
                        val distTip = submit.distance?.let { "（距离 ${it.toInt()} 米）" }.orEmpty()
                        return@withContext SingleSignOutcome(
                            session.phone,
                            session.name,
                            SignOutcomeStatus.WRONG_POSITION,
                            "位置不在允许范围内$distTip"
                        )
                    }
                }

                is SubmitReply.FaceEnvAbnormal -> {
                    if (detail.isFaceRequired && faceRetryCount < 2) {
                        faceRetryCount++
                        val nextFaceId = resolveFreshFaceObjectId(session, attemptOffset = faceRetryCount)
                        if (!nextFaceId.isNullOrBlank()) {
                            currentParams = currentParams.copy(faceObjectId = nextFaceId)
                        } else {
                            return@withContext SingleSignOutcome(
                                session.phone,
                                session.name,
                                SignOutcomeStatus.FAILED,
                                "环境异常（人脸照重复/相似度过高）：请在「寝室」多添加几张不同背景照片，或在签到页临时选新图"
                            )
                        }
                    } else {
                        return@withContext SingleSignOutcome(
                            session.phone,
                            session.name,
                            SignOutcomeStatus.FAILED,
                            "环境异常（人脸照重复/相似度过高）：请在「寝室」多添加 2~3 张不同背景/光线的自拍后重试"
                        )
                    }
                }

                is SubmitReply.Error -> {
                    return@withContext SingleSignOutcome(session.phone, session.name, SignOutcomeStatus.FAILED, submit.message)
                }
            }
        }
        SingleSignOutcome(session.phone, session.name, SignOutcomeStatus.FAILED, "签到重试次数超限")
    }

    /**
     * 优先从本地人脸照片池轮换选图并实时生成抗相似度变体后上传全新 objectId；
     * 若本地池为空，先将云端底照缓存到本地再做变换上传，绝不重复裸用同一云端 objectId。
     */
    private suspend fun resolveFreshFaceObjectId(
        session: ChaoxingSession,
        attemptOffset: Int
    ): String? {
        val latestAccount = store.current.accounts.firstOrNull { it.phone == session.phone } ?: session.account
        val validPool = latestAccount.localFacePaths.filter { File(it).exists() }
        if (validPool.isNotEmpty()) {
            val pickIndex = ((latestAccount.nextFaceIndex % validPool.size) + validPool.size) % validPool.size
            val chosenPath = validPool[pickIndex]
            val nextIdx = (pickIndex + 1) % validPool.size
            val updated = latestAccount.copy(localFacePaths = validPool, nextFaceIndex = nextIdx)
            session.account = updated
            store.upsertAccount(updated)
            return runCatching {
                FaceAndCloudApi.uploadFaceFileFresh(session, chosenPath, variantIndex = attemptOffset + pickIndex)
            }.getOrNull()
        }

        // 无本地池时：拉取已有或云端留存底照到本地并做变换上传
        val cloudId = latestAccount.faceObjectId?.takeIf { it.isNotBlank() }
            ?: runCatching { FaceAndCloudApi.fetchProfileFaceObjectId(session) }.getOrNull()
            ?: return null

        val cachedPath = FaceAndCloudApi.downloadCloudFaceToLocal(session, context, cloudId)
        if (!cachedPath.isNullOrBlank()) {
            val updated = latestAccount.copy(
                faceObjectId = cloudId,
                localFacePaths = listOf(cachedPath),
                nextFaceIndex = 0
            )
            session.account = updated
            store.upsertAccount(updated)
            return runCatching {
                FaceAndCloudApi.uploadFaceFileFresh(session, cachedPath, variantIndex = attemptOffset)
            }.getOrElse { cloudId }
        }
        return cloudId
    }

    private enum class PreSignState { READY, ALREADY_SIGNED, EXPIRED }

    private suspend fun preSign(session: ChaoxingSession, activity: SignActivityInfo): PreSignState {
        fun callPreSign() = if (activity.isOldSignVersion) {
            val url = URL_PRE_SIGN_OLD.newBuilder()
                .addQueryParameter("activeId", activity.activeId.toString())
                .addQueryParameter("code", "")
                .addQueryParameter("uid", session.puid.toString())
                .addQueryParameter("courseId", activity.courseId.toString())
                .addQueryParameter("classId", activity.classId.toString())
                .addQueryParameter("general", "0")
                .addQueryParameter("chatId", (activity.chatId ?: 0L).toString())
                .addQueryParameter("appType", "0")
                .addQueryParameter("tid", "null")
                .addQueryParameter("atype", "null")
                .addQueryParameter("sys", "0")
                .build()
            session.newCall(Request.Builder().get().url(url).build()).execute()
        } else {
            session.newCall(
                Request.Builder()
                    .url(buildPreSignUrl(session, activity))
                    .post(FormBody.Builder().addEncoded("ext", activity.extContent).build())
                    .build()
            ).execute()
        }

        var response = callPreSign()
        if (response.code == 403) {
            response.close()
            if (!session.reLogin()) throw ChaoxingException("账号登录已过期")
            response = callPreSign()
            if (response.code == 403) {
                response.close()
                throw ChaoxingException("账号登录已过期")
            }
        }

        return response.use { resp ->
            val body = resp.ensureOkBody()
            if (resp.code == 302 || body.contains("校验失败，未查询到活动数据")) {
                throw ChaoxingException("该账号不在本课程班级中")
            }
            if (!activity.isOldSignVersion) {
                runCatching { postAnalysis(session, activity.activeId) }
            }
            if (body.contains("下次早点哦")) return@use PreSignState.EXPIRED
            val status = PRIMARY_ATTEND_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: SIGN_STATUS_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (status != null && status in SIGNED_STATUSES) PreSignState.ALREADY_SIGNED
            else PreSignState.READY
        }
    }

    private fun postAnalysis(session: ChaoxingSession, activeId: Long) {
        val body = session.newCall(
            Request.Builder().get().url(
                URL_ANALYSIS.newBuilder().addQueryParameter("aid", activeId.toString()).build()
            ).build()
        ).execute().use { it.ensureOkBody() }
        val code = ANALYSIS_CODE_REGEX.find(body)?.groupValues?.getOrNull(1) ?: return
        session.newCall(
            Request.Builder().get().url(
                URL_ANALYSIS2.newBuilder().addQueryParameter("code", code).build()
            ).build()
        ).execute().close()
    }

    private fun buildPreSignUrl(session: ChaoxingSession, activity: SignActivityInfo): HttpUrl =
        URL_PRE_SIGN.newBuilder()
            .addQueryParameter("courseId", activity.courseId.toString())
            .addQueryParameter("classId", activity.classId.toString())
            .addQueryParameter("activePrimaryId", activity.activeId.toString())
            .addQueryParameter("general", "1")
            .addQueryParameter("sys", "1")
            .addQueryParameter("ls", "1")
            .addQueryParameter("appType", "15")
            .addQueryParameter("uid", session.puid.toString())
            .addQueryParameter("isTeacherViewOpen", "0")
            .build()

    private sealed class SubmitReply {
        data object Success : SubmitReply()
        data object AlreadySigned : SubmitReply()
        data object Expired : SubmitReply()
        data object QrExpired : SubmitReply()
        data object DuplicatedDevice : SubmitReply()
        data class NeedCaptcha(val enc2: String?) : SubmitReply()
        data class WrongPosition(val distance: Float?) : SubmitReply()
        data class FaceEnvAbnormal(val message: String) : SubmitReply()
        data class Error(val message: String) : SubmitReply()
    }

    private suspend fun executeSubmit(
        session: ChaoxingSession,
        activity: SignActivityInfo,
        detail: SignDetailInfo,
        params: SignRequestParams,
        signEnc2: String?,
        captchaValidate: String?,
        referer: String
    ): SubmitReply {
        val activeId = params.qrPayload?.activeId ?: activity.activeId
        val jitterLoc = params.location?.let { loc ->
            val p = CoordTransform.randomize(loc.latitude, loc.longitude, loc.isTightened)
            loc.copy(latitude = p.latitude, longitude = p.longitude)
        }

        if (activity.isOldSignVersion) {
            return submitOldSign(session, activity, detail, params, jitterLoc)
        }

        val form = FormBody.Builder()
            .add("activeId", activeId.toString())
            .add("courseId", activity.courseId.toString())
            .add("uid", session.puid.toString())
            .add("clientip", "")
            .add("appType", "15")
            .add("fid", session.fid.toString())
            .add("name", session.name)
            .add("deviceCode", session.deviceCode)

        if (captchaValidate != null) form.add("validate", captchaValidate)
        if (signEnc2 != null) form.add("enc2", signEnc2)

        when (detail.signType) {
            SignType.LOCATION -> {
                val loc = jitterLoc ?: throw ChaoxingException("请先选择或配置签到坐标")
                form.add("address", loc.address)
                    .add("latitude", loc.latitude.toString())
                    .add("longitude", loc.longitude.toString())
                    .add("ifTiJiao", "1")
                    .add("vpProbability", "-1")
                    .add("vpStrategy", "")
                    .add("locationResult", buildLocationJson(loc, isMockData = true))
            }

            SignType.QRCODE -> {
                val qr = params.qrPayload ?: throw ChaoxingException("请先扫描签到二维码")
                if (!qr.enc.isNullOrBlank()) form.add("enc", qr.enc)
                form.add("latitude", "-1")
                    .add("longitude", "-1")
                    .add("vpProbability", "-1")
                    .add("vpStrategy", "")
                if (jitterLoc != null) {
                    form.add("location", buildLocationJson(jitterLoc, isMockData = false))
                    form.add("locationResult", buildLocationJson(jitterLoc, isMockData = true))
                }
            }

            SignType.GESTURE -> {
                val code = params.gestureCode?.takeIf { it.isNotBlank() }
                    ?: throw ChaoxingException("缺少手势签到码")
                form.add("signCode", code)
                    .add("latitude", jitterLoc?.let { "%.6f".format(Locale.US, it.latitude) } ?: "-1")
                    .add("longitude", jitterLoc?.let { "%.6f".format(Locale.US, it.longitude) } ?: "-1")
                if (jitterLoc != null) {
                    form.add("location", buildLocationJson(jitterLoc, isMockData = false))
                    form.add("locationResult", buildLocationJson(jitterLoc, isMockData = true))
                }
            }

            SignType.PASSWORD -> {
                val code = params.passwordCode?.takeIf { it.isNotBlank() }
                    ?: throw ChaoxingException("请输入签到码")
                form.add("signCode", code)
                    .add("latitude", jitterLoc?.let { "%.6f".format(Locale.US, it.latitude) } ?: "-1")
                    .add("longitude", jitterLoc?.let { "%.6f".format(Locale.US, it.longitude) } ?: "-1")
                if (jitterLoc != null) {
                    form.add("location", buildLocationJson(jitterLoc, isMockData = false))
                    form.add("locationResult", buildLocationJson(jitterLoc, isMockData = true))
                }
            }

            SignType.CLICK_OR_PHOTO, SignType.UNKNOWN -> {
                form.add("useragent", "")
                    .add("latitude", "-1")
                    .add("longitude", "-1")
                if (!params.photoObjectId.isNullOrBlank()) {
                    form.add("objectId", params.photoObjectId)
                }
            }
        }

        if (detail.isFaceRequired && !params.faceObjectId.isNullOrBlank()) {
            val (faceEnc, faceCode) = try {
                FaceAndCloudApi.checkFaceResultAndGetEnc(
                    session = session,
                    objectId = params.faceObjectId,
                    activeId = activeId,
                    refererUrl = referer
                )
            } catch (e: FaceCheckException) {
                return if (e.isEnvironmentAbnormal) {
                    SubmitReply.FaceEnvAbnormal(e.message ?: "当前环境异常")
                } else {
                    SubmitReply.Error(e.message ?: "人脸校验失败")
                }
            }
            form.add("currentFaceId", params.faceObjectId)
                .add("ifCFP", "0")
                .add("faceEnc", faceEnc)
                .add("faceCode", faceCode)
                .add("faceFailConfirmed", "0")
        }

        val request = Request.Builder()
            .url(URL_SIGN)
            .header("Referer", referer)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("X-Requested-With", "XMLHttpRequest")
            .post(form.build())
            .build()

        return sendAndParseSignResponse(session, request, retriedFaceConfirm = false)
    }

    private fun submitOldSign(
        session: ChaoxingSession,
        activity: SignActivityInfo,
        detail: SignDetailInfo,
        params: SignRequestParams,
        jitterLoc: SignLocationParam?
    ): SubmitReply {
        val request = if (detail.signType == SignType.LOCATION) {
            val loc = jitterLoc ?: throw ChaoxingException("缺少位置参数")
            Request.Builder().url(URL_SIGN_OLD).post(
                FormBody.Builder()
                    .add("address", loc.address)
                    .add("activeId", activity.activeId.toString())
                    .add("uid", session.puid.toString())
                    .add("clientip", "")
                    .add("useragent", "")
                    .add("latitude", loc.latitude.toString())
                    .add("longitude", loc.longitude.toString())
                    .add("fid", "")
                    .add("ifTiJiao", "1")
                    .build()
            ).build()
        } else {
            val url = URL_SIGN_OLD.newBuilder()
                .addQueryParameter("activeId", activity.activeId.toString())
                .addQueryParameter("uid", session.puid.toString())
                .addQueryParameter("clientip", "")
                .addQueryParameter("useragent", "")
                .addQueryParameter("latitude", "-1")
                .addQueryParameter("longitude", "-1")
                .addQueryParameter("fid", "0")
                .apply {
                    if (activity.courseId > 0L) addQueryParameter("courseId", activity.courseId.toString())
                    if (activity.classId > 0) addQueryParameter("classId", activity.classId.toString())
                    params.qrPayload?.enc?.let { addQueryParameter("enc", it) }
                    params.photoObjectId?.let { addQueryParameter("objectId", it) }
                }
                .build()
            Request.Builder().get().url(url).build()
        }
        return sendAndParseSignResponse(session, request, retriedFaceConfirm = false)
    }

    private fun sendAndParseSignResponse(
        session: ChaoxingSession,
        request: Request,
        retriedFaceConfirm: Boolean
    ): SubmitReply {
        val result = session.newCall(request).execute().use { it.ensureOkBody() }.trim()
        return when {
            result == "success" -> SubmitReply.Success
            result == "您已签到过了" -> SubmitReply.AlreadySigned
            result == "success2" -> SubmitReply.Expired
            result == "签到失败，请重新扫描。" -> SubmitReply.QrExpired
            result == "fail-need-qrcode" -> SubmitReply.Error("需要扫描现场二维码")
            result.contains("同一设备不允许重复签到") -> SubmitReply.DuplicatedDevice
            result.startsWith("errorLocation") -> {
                val dist = result.split("_").getOrNull(1)?.toFloatOrNull()
                SubmitReply.WrongPosition(dist)
            }
            result == "validate" || result.startsWith("validate_") -> {
                val enc2 = result.removePrefix("validate_").takeIf { it != result && it.isNotBlank() }
                SubmitReply.NeedCaptcha(enc2)
            }
            result.startsWith("faceFail_") && !retriedFaceConfirm -> {
                val failCode = result.removePrefix("faceFail_").toIntOrNull()
                    ?: return SubmitReply.Error("人脸校验未通过")
                val orig = request.body as? FormBody ?: return SubmitReply.Error("人脸校验未通过")
                val rebuilt = FormBody.Builder()
                for (i in 0 until orig.size) {
                    val name = orig.name(i)
                    if (name != "faceFailCode" && name != "faceFailConfirmed") {
                        rebuilt.add(name, orig.value(i))
                    }
                }
                rebuilt.add("faceFailCode", failCode.toString())
                rebuilt.add("faceFailConfirmed", "1")
                sendAndParseSignResponse(
                    session,
                    request.newBuilder().post(rebuilt.build()).build(),
                    retriedFaceConfirm = true
                )
            }
            FaceAndCloudApi.isEnvAbnormalMessage(result) -> SubmitReply.FaceEnvAbnormal(result)
            result.startsWith("[face]") -> {
                val msg = result.removePrefix("[face]")
                if (FaceAndCloudApi.isEnvAbnormalMessage(msg)) SubmitReply.FaceEnvAbnormal(msg)
                else SubmitReply.Error(msg)
            }
            else -> SubmitReply.Error(result.ifBlank { "未知签到错误" })
        }
    }

    private fun buildLocationJson(loc: SignLocationParam, isMockData: Boolean): String =
        buildJsonObject {
            put("result", 1)
            put("latitude", "%.6f".format(Locale.US, loc.latitude).toDouble())
            put("longitude", "%.6f".format(Locale.US, loc.longitude).toDouble())
            put("address", loc.address)
            if (isMockData) {
                put("mockData", "{\"strategy\":0,\"probability\":-1}")
            }
        }.toString()
}
