package com.dormsign.app.core.protocol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import com.dormsign.app.core.network.ChaoxingException
import com.dormsign.app.core.network.ensureOkBody
import com.dormsign.app.core.network.obj
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.core.network.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.TreeMap
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

class FaceCheckException(
    message: String,
    val isEnvironmentAbnormal: Boolean = false
) : ChaoxingException(message)

object FaceAndCloudApi {
    const val URL_SHARED_IMAGE = "https://p.cldisk.com/star4/%s/origin.jpg"
    private val URL_CLOUD_TOKEN = "https://pan-yz.chaoxing.com/api/token/uservalid".toHttpUrl()
    private const val URL_CLOUD_UPLOAD = "https://pan-yz.chaoxing.com/upload?_from=mobilelearn&_token="
    private val URL_PROFILE_FACE =
        "https://mobilelearn.chaoxing.com/v2/apis/sign/collectionfilephotoEnc?DB_STRATEGY=DEFAULT".toHttpUrl()
    private val URL_CHECK_FACE =
        "https://mobilelearn.chaoxing.com/pptSign/check-face-result?DB_STRATEGY=PRIMARY_KEY&STRATEGY_PARA=activeId".toHttpUrl()

    suspend fun getCloudToken(session: ChaoxingSession): String = withContext(Dispatchers.IO) {
        session.cloudToken?.let { return@withContext it }
        val raw = session.newCall(Request.Builder().get().url(URL_CLOUD_TOKEN).build()).execute().use {
            it.ensureOkBody()
        }
        val token = parseJsonObject(raw).str("_token")
            ?: throw ChaoxingException("获取云盘上传凭证失败")
        session.cloudToken = token
        token
    }

    suspend fun uploadImageUri(
        session: ChaoxingSession,
        context: Context,
        uri: Uri,
        applyAntiDuplicateFilter: Boolean = true
    ): String = withContext(Dispatchers.IO) {
        val rawBitmap = decodeScaledBitmapFromUri(context, uri, maxSide = 1280)
            ?: throw ChaoxingException("无法读取所选图片")
        val finalBitmap = if (applyAntiDuplicateFilter) {
            applyAntiSimilarityTransform(rawBitmap, variantSeed = Random.nextInt())
        } else {
            rawBitmap
        }
        try {
            uploadBitmap(session, finalBitmap, quality = Random.nextInt(74, 89))
        } finally {
            if (finalBitmap !== rawBitmap) finalBitmap.recycle()
            rawBitmap.recycle()
        }
    }

    /**
     * 将用户从相册选择的一张或多张人脸照片持久化到应用私有目录，供人脸签到轮换使用。
     */
    suspend fun saveFaceUrisToLocalPool(
        context: Context,
        phone: String,
        uris: List<Uri>
    ): List<String> = withContext(Dispatchers.IO) {
        val dir = File(context.applicationContext.filesDir, "faces/$phone").apply { mkdirs() }
        val saved = mutableListOf<String>()
        uris.forEach { uri ->
            val bmp = decodeScaledBitmapFromUri(context, uri, maxSide = 1280) ?: return@forEach
            try {
                val outFile = File(dir, "face_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg")
                outFile.outputStream().use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                }
                saved += outFile.absolutePath
            } finally {
                bmp.recycle()
            }
        }
        saved
    }

    fun deleteLocalFaceFiles(paths: List<String>) {
        paths.forEach { p -> runCatching { File(p).delete() } }
    }

    /**
     * 将学习通云端留存的人脸底照拉取到本地，以便每次签到时做抗内容相似度变换后上传全新 objectId，
     * 避免直接重复使用同一云端 objectId 触发「当前环境异常」。
     */
    suspend fun downloadCloudFaceToLocal(
        session: ChaoxingSession,
        context: Context,
        objectId: String
    ): String? = withContext(Dispatchers.IO) {
        if (objectId.isBlank()) return@withContext null
        val url = URL_SHARED_IMAGE.format(objectId)
        val bytes = runCatching {
            session.newCall(Request.Builder().get().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.bytes()
            }
        }.getOrNull() ?: return@withContext null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
        try {
            val dir = File(context.applicationContext.filesDir, "faces/${session.phone}").apply { mkdirs() }
            val outFile = File(dir, "cloud_${objectId.take(12)}.jpg")
            outFile.outputStream().use { fos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            outFile.absolutePath
        } finally {
            bmp.recycle()
        }
    }

    /**
     * 读取本地人脸原图，每次实时施加抗内容相似度变换（几何裁剪/轻微旋转与镜像/色温光照扰动/边缘暗角/尺寸随机化）
     * 后上传获取全新的 objectId，避免触发学习通内容相似度重复检测。
     */
    suspend fun uploadFaceFileFresh(
        session: ChaoxingSession,
        localFilePath: String,
        variantIndex: Int = 0
    ): String = withContext(Dispatchers.IO) {
        val file = File(localFilePath)
        if (!file.exists()) throw ChaoxingException("本地人脸照片文件不存在")
        val rawBitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw ChaoxingException("无法解码本地人脸照片")
        val transformed = applyAntiSimilarityTransform(
            src = rawBitmap,
            variantSeed = (System.nanoTime().toInt() xor (variantIndex * 7919))
        )
        try {
            uploadBitmap(session, transformed, quality = Random.nextInt(73, 88))
        } finally {
            if (transformed !== rawBitmap) transformed.recycle()
            rawBitmap.recycle()
        }
    }

    suspend fun uploadBitmap(
        session: ChaoxingSession,
        bitmap: Bitmap,
        quality: Int = 78
    ): String = withContext(Dispatchers.IO) {
        val token = getCloudToken(session)
        val jpegBytes = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(65, 92), out)
            out.toByteArray()
        }
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("puid", session.puid.toString())
            .addFormDataPart(
                "file",
                "${UUID.randomUUID()}.jpg",
                jpegBytes.toRequestBody("image/jpeg".toMediaType())
            )
            .build()

        val raw = session.newCall(
            Request.Builder().url(URL_CLOUD_UPLOAD + token).post(body).build()
        ).execute().use { it.ensureOkBody() }

        parseJsonObject(raw).str("objectId")
            ?: throw ChaoxingException("上传图片失败，未返回 objectId")
    }

    suspend fun fetchProfileFaceObjectId(session: ChaoxingSession): String = withContext(Dispatchers.IO) {
        val raw = session.newCall(Request.Builder().get().url(URL_PROFILE_FACE).build()).execute().use {
            it.ensureOkBody()
        }
        val objectId = parseJsonObject(raw).obj("data")?.str("oldObjectId")
        if (objectId.isNullOrBlank()) {
            throw ChaoxingException("该账号未在学习通留存过人脸照片，请手动选择照片上传")
        }
        objectId
    }

    suspend fun checkFaceResultAndGetEnc(
        session: ChaoxingSession,
        objectId: String,
        activeId: Long,
        refererUrl: String
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val faceResultJson = buildFaceResultJson(session.clientId, objectId)
        val url = URL_CHECK_FACE.newBuilder()
            .addQueryParameter("activeId", activeId.toString())
            .addQueryParameter("faceResult", faceResultJson)
            .build()
        val raw = session.newCall(
            Request.Builder().get().url(url).header("Referer", refererUrl).build()
        ).execute().use { it.ensureOkBody() }
        val json = parseJsonObject(raw)
        val enc = json.str("enc")
        if (enc.isNullOrBlank()) {
            val serverMsg = json.str("msg")
                ?: json.str("errorMsg")
                ?: json.str("message")
                ?: raw.take(120)
            val isEnvAbnormal = isEnvAbnormalMessage(serverMsg) || isEnvAbnormalMessage(raw)
            throw FaceCheckException(
                message = serverMsg.ifBlank { "人脸校验未返回 enc" },
                isEnvironmentAbnormal = isEnvAbnormal
            )
        }
        enc to json.str("code").orEmpty()
    }

    fun isEnvAbnormalMessage(text: String): Boolean =
        text.contains("环境异常") || text.contains("重新进入签到")

    private fun buildFaceResultJson(clientId: String?, objectId: String): String {
        val cxtime = System.currentTimeMillis().toString()
        val decrypted = clientId?.let { DeviceFingerprint.decryptClientId(it) }
        val cxcid = decrypted?.str("cid")
        val sc = decrypted?.str("sc")

        val signToken = if (!cxcid.isNullOrBlank() && !sc.isNullOrBlank()) {
            val tree = TreeMap<String, String>().apply {
                put("currentFaceId", objectId)
                put("LiveDetectionStatus", "1")
                put("collectStatus", "1")
                put("cxtime", cxtime)
                put("cxcid", cxcid)
            }
            val raw = buildString {
                tree.forEach { (k, v) -> append(k).append(v) }
                append(sc)
            }
            DeviceFingerprint.md5Hex(raw)
        } else {
            null
        }

        return buildJsonObject {
            put("currentFaceId", objectId)
            put("LiveDetectionStatus", 1)
            put("collectStatus", 1)
            put("cxtime", cxtime)
            if (!cxcid.isNullOrBlank() && !signToken.isNullOrBlank()) {
                put("cxcid", cxcid)
                put("signToken", signToken)
            }
        }.toString()
    }

    /**
     * 针对内容相似度检测（感知哈希/构图/光照分布）的多维自然变换，同时保持五官清晰与人脸比例正常：
     * 1. 非对称视野微裁剪（84%~93%）+ 偏移构图
     * 2. 轻微旋转（±2.2°~5.2°）+ 随机水平镜像
     * 3. 独立 RGB 色温/白平衡/亮度/对比度扰动（模拟不同教室光源）
     * 4. 轻度边缘暗角光影 + 随机输出尺寸（720~940px）
     */
    private fun applyAntiSimilarityTransform(src: Bitmap, variantSeed: Int): Bitmap {
        val rng = Random(variantSeed)
        val srcW = src.width.coerceAtLeast(16)
        val srcH = src.height.coerceAtLeast(16)

        // 1. 非对称随机裁剪（保留 84%~93% 视野，避免裁到人脸）
        val cropRatioW = 0.84f + rng.nextFloat() * 0.09f
        val cropRatioH = 0.84f + rng.nextFloat() * 0.09f
        val cropW = (srcW * cropRatioW).roundToInt().coerceIn(16, srcW)
        val cropH = (srcH * cropRatioH).roundToInt().coerceIn(16, srcH)
        val maxDx = (srcW - cropW).coerceAtLeast(0)
        val maxDy = (srcH - cropH).coerceAtLeast(0)
        val offsetX = if (maxDx > 0) rng.nextInt(maxDx + 1) else 0
        val offsetY = if (maxDy > 0) rng.nextInt(maxDy + 1) else 0

        val cropped = Bitmap.createBitmap(src, offsetX, offsetY, cropW, cropH)

        // 2. 随机目标输出尺寸（打破固定分辨率指纹）
        val targetLongSide = rng.nextInt(720, 940)
        val scaleBase = targetLongSide.toFloat() / max(cropW, cropH).toFloat()
        val outW = (cropW * scaleBase).roundToInt().coerceAtLeast(240)
        val outH = (cropH * scaleBase).roundToInt().coerceAtLeast(240)

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // 3. 轻微旋转 + 放大补偿黑边 + 随机水平镜像
        val angleMag = 2.2f + rng.nextFloat() * 3.0f
        val rotateDeg = if (rng.nextBoolean()) angleMag else -angleMag
        val flipX = if (rng.nextBoolean()) -1f else 1f
        val edgeScale = 1.09f

        val matrix = Matrix().apply {
            postTranslate(-cropW / 2f, -cropH / 2f)
            postScale(scaleBase * edgeScale * flipX, scaleBase * edgeScale)
            postRotate(rotateDeg)
            postTranslate(outW / 2f, outH / 2f)
        }

        // 4. 教室环境光照色温/对比度/亮度扰动
        val contrast = 0.94f + rng.nextFloat() * 0.14f
        val brightness = rng.nextFloat() * 18f - 9f
        val rGain = contrast * (0.95f + rng.nextFloat() * 0.10f)
        val gGain = contrast * (0.96f + rng.nextFloat() * 0.08f)
        val bGain = contrast * (0.94f + rng.nextFloat() * 0.12f)
        val cm = ColorMatrix(
            floatArrayOf(
                rGain, 0f, 0f, 0f, brightness,
                0f, gGain, 0f, 0f, brightness * 0.85f,
                0f, 0f, bGain, 0f, brightness * 0.9f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawColor(Color.rgb(rng.nextInt(20, 45), rng.nextInt(20, 45), rng.nextInt(20, 45)))
        canvas.drawBitmap(cropped, matrix, paint)
        cropped.recycle()

        // 5. 轻度边缘光影暗角（中心完全透明不遮挡人脸五官）
        val cx = outW * (0.45f + rng.nextFloat() * 0.10f)
        val cy = outH * (0.42f + rng.nextFloat() * 0.12f)
        val radius = max(outW, outH) * (0.68f + rng.nextFloat() * 0.15f)
        val edgeAlpha = rng.nextInt(18, 42)
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                radius,
                intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(edgeAlpha, 0, 0, 0)),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), vignettePaint)

        return out
    }

    private fun decodeScaledBitmapFromUri(context: Context, uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val origMax = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (origMax > 0 && origMax / sample > maxSide * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }
}
