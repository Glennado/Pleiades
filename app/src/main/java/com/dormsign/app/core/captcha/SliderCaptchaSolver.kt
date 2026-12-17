package com.dormsign.app.core.captcha

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import com.dormsign.app.core.network.ChaoxingException
import com.dormsign.app.core.network.boolVal
import com.dormsign.app.core.network.ensureOkBody
import com.dormsign.app.core.network.intVal
import com.dormsign.app.core.network.longVal
import com.dormsign.app.core.network.obj
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.core.network.str
import com.dormsign.app.core.protocol.ChaoxingSession
import com.dormsign.app.core.protocol.DeviceFingerprint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.nio.FloatBuffer
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

data class CaptchaChallenge(
    val captchaId: String,
    val type: String,
    val version: String,
    val token: String,
    val captchaKey: String,
    val iv: String,
    val shadeImageUrl: String,
    val cutoutImageUrl: String
)

class SliderCaptchaSolver(private val context: Context) {
    companion object {
        private const val MODEL_FILENAME = "captcha.ort"
        private const val MODEL_INPUT_SIZE = 640
        private const val SCORE_THRESHOLD = 0.25f
        private const val NMS_IOU_THRESHOLD = 0.45f
        private const val EDGE_OFFSET = 4
        private const val DEFAULT_CAPTCHA_ID = "Qt9FIw9o4pwRjOyqM6yizZBh682qN2TU"

        private val URL_CAPTCHA_CONF =
            "https://captcha.chaoxing.com/captcha/get/conf?callback=cx_captcha_function".toHttpUrl()
        private val URL_CAPTCHA_IMAGE =
            "https://captcha.chaoxing.com/captcha/get/verification/image".toHttpUrl()
        private val URL_CAPTCHA_RESULT =
            "https://captcha.chaoxing.com/captcha/check/verification/result?callback=cx_captcha_function".toHttpUrl()
    }

    @Volatile
    private var ortSession: OrtSession? = null

    @Volatile
    private var isModelFailed = false

    private fun ensureSession(): OrtSession? {
        if (ortSession != null) return ortSession
        if (isModelFailed) return null
        return synchronized(this) {
            if (ortSession != null) return@synchronized ortSession
            if (isModelFailed) return@synchronized null
            runCatching {
                context.applicationContext.assets.open(MODEL_FILENAME).use { stream ->
                    OrtEnvironment.getEnvironment().createSession(stream.readBytes())
                }.also { ortSession = it }
            }.onFailure {
                isModelFailed = true
            }.getOrNull()
        }
    }

    suspend fun autoSolve(
        session: ChaoxingSession,
        refererUrl: String,
        maxAttempts: Int = 3
    ): String? = withContext(Dispatchers.IO) {
        if (ensureSession() == null) return@withContext null
        repeat(maxAttempts) {
            val validate = runCatching {
                val challenge = fetchChallenge(session, refererUrl)
                val bitmap = downloadBitmap(session, challenge.shadeImageUrl)
                    ?: return@runCatching null
                val xOffset = try {
                    predictXOffset(bitmap)
                } finally {
                    bitmap.recycle()
                } ?: return@runCatching null
                verifyResult(session, challenge, xOffset.toFloat(), refererUrl)
            }.getOrNull()
            if (!validate.isNullOrBlank()) return@withContext validate
        }
        null
    }

    suspend fun fetchChallenge(
        session: ChaoxingSession,
        refererUrl: String
    ): CaptchaChallenge = withContext(Dispatchers.IO) {
        val confUrl = URL_CAPTCHA_CONF.newBuilder()
            .addQueryParameter("captchaId", DEFAULT_CAPTCHA_ID)
            .addQueryParameter("_", System.currentTimeMillis().toString())
            .build()
        val serverTime = session.newCall(Request.Builder().get().url(confUrl).build()).execute().use {
            val json = unwrapJsonp(it.ensureOkBody())
            json.longVal("t") ?: System.currentTimeMillis()
        }

        val type = "slide"
        val captchaKey = DeviceFingerprint.md5Hex("$serverTime${UUID.randomUUID()}")
        val iv = DeviceFingerprint.md5Hex("$DEFAULT_CAPTCHA_ID$type${System.currentTimeMillis()}${UUID.randomUUID()}")
        val token = DeviceFingerprint.md5Hex("$serverTime$DEFAULT_CAPTCHA_ID$type$captchaKey") + ":${serverTime + 300_000L}"

        val imgUrl = URL_CAPTCHA_IMAGE.newBuilder()
            .addQueryParameter("callback", "cx_captcha_function")
            .addQueryParameter("captchaId", DEFAULT_CAPTCHA_ID)
            .addQueryParameter("type", type)
            .addQueryParameter("version", "1.1.20")
            .addQueryParameter("captchaKey", captchaKey)
            .addQueryParameter("token", token)
            .addQueryParameter("referer", refererUrl)
            .addQueryParameter("iv", iv)
            .addQueryParameter("_", System.currentTimeMillis().toString())
            .build()

        session.newCall(Request.Builder().get().url(imgUrl).build()).execute().use {
            val json = unwrapJsonp(it.ensureOkBody())
            val vo = json.obj("imageVerificationVo")
                ?: throw ChaoxingException("获取滑块验证码图片失败")
            CaptchaChallenge(
                captchaId = DEFAULT_CAPTCHA_ID,
                type = type,
                version = "1.1.20",
                token = json.str("token").orEmpty(),
                captchaKey = captchaKey,
                iv = iv,
                shadeImageUrl = vo.str("shadeImage") ?: throw ChaoxingException("验证码缺少背景图"),
                cutoutImageUrl = vo.str("cutoutImage") ?: throw ChaoxingException("验证码缺少滑块图")
            )
        }
    }

    suspend fun verifyResult(
        session: ChaoxingSession,
        challenge: CaptchaChallenge,
        xPosition: Float,
        refererUrl: String
    ): String? = withContext(Dispatchers.IO) {
        val url = URL_CAPTCHA_RESULT.newBuilder()
            .addQueryParameter("captchaId", challenge.captchaId)
            .addQueryParameter("type", challenge.type)
            .addQueryParameter("token", challenge.token)
            .addQueryParameter("textClickArr", "[{\"x\":${xPosition.toInt()}}]")
            .addQueryParameter("coordinate", "[]")
            .addQueryParameter("runEnv", "10")
            .addQueryParameter("version", challenge.version)
            .addQueryParameter("t", "a")
            .addQueryParameter("iv", challenge.iv)
            .addQueryParameter("_", System.currentTimeMillis().toString())
            .build()

        session.newCall(
            Request.Builder().get().url(url).header("Referer", refererUrl).build()
        ).execute().use {
            val json = unwrapJsonp(it.ensureOkBody())
            if (json.intVal("error") == 1) return@use null
            if (json.boolVal("result") != true) return@use null
            val extraRaw = json.str("extraData").orEmpty().replace("\\\"", "\"")
            parseJsonObject(extraRaw).str("validate")
        }
    }

    private fun downloadBitmap(session: ChaoxingSession, url: String): Bitmap? {
        return session.newCall(Request.Builder().get().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val bytes = resp.body?.bytes() ?: return@use null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }

    private fun predictXOffset(original: Bitmap): Int? {
        val session = ensureSession() ?: return null
        val env = OrtEnvironment.getEnvironment()
        val paddedLength = max(original.width, original.height)
        val padded = Bitmap.createBitmap(paddedLength, paddedLength, Bitmap.Config.ARGB_8888)
        var scaled: Bitmap? = null
        try {
            Canvas(padded).drawBitmap(original, 0f, 0f, null)
            scaled = Bitmap.createScaledBitmap(padded, MODEL_INPUT_SIZE, MODEL_INPUT_SIZE, true)
            val pixels = IntArray(MODEL_INPUT_SIZE * MODEL_INPUT_SIZE)
            scaled.getPixels(pixels, 0, MODEL_INPUT_SIZE, 0, 0, MODEL_INPUT_SIZE, MODEL_INPUT_SIZE)
            val count = pixels.size
            val input = FloatArray(count * 3)
            for (i in pixels.indices) {
                val p = pixels[i]
                input[i] = ((p shr 16) and 0xFF) / 255f
                input[count + i] = ((p shr 8) and 0xFF) / 255f
                input[count * 2 + i] = (p and 0xFF) / 255f
            }
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(1, 3, MODEL_INPUT_SIZE.toLong(), MODEL_INPUT_SIZE.toLong())
            ).use { tensor ->
                session.run(mapOf("images" to tensor)).use { results ->
                    @Suppress("UNCHECKED_CAST")
                    val output = (results[0].value as Array<Array<FloatArray>>)[0]
                    val cx = output[0]
                    val cy = output[1]
                    val w = output[2]
                    val h = output[3]
                    val scores = output[4]
                    val boxes = cx.indices.mapNotNull { idx ->
                        val sc = scores[idx]
                        if (sc < SCORE_THRESHOLD) null
                        else Box(cx[idx] - w[idx] / 2f, cy[idx] - h[idx] / 2f, w[idx], h[idx], sc)
                    }
                    val best = nms(boxes).maxByOrNull { it.score } ?: return null
                    return (best.x * paddedLength / MODEL_INPUT_SIZE - EDGE_OFFSET + 0.5f).toInt()
                }
            }
        } finally {
            scaled?.recycle()
            padded.recycle()
        }
    }

    private fun nms(boxes: List<Box>): List<Box> {
        val sorted = boxes.sortedByDescending { it.score }.toMutableList()
        val kept = mutableListOf<Box>()
        while (sorted.isNotEmpty()) {
            val head = sorted.removeAt(0)
            kept += head
            sorted.removeAll { iou(head, it) > NMS_IOU_THRESHOLD }
        }
        return kept
    }

    private fun iou(a: Box, b: Box): Float {
        val iw = min(a.x + a.w, b.x + b.w) - max(a.x, b.x)
        val ih = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
        if (iw <= 0f || ih <= 0f) return 0f
        val inter = iw * ih
        return inter / (a.w * a.h + b.w * b.h - inter)
    }

    private fun unwrapJsonp(raw: String) =
        parseJsonObject(raw.trim().removePrefix("cx_captcha_function(").removeSuffix(")"))

    private data class Box(val x: Float, val y: Float, val w: Float, val h: Float, val score: Float)
}
