package com.dormsign.app.core.campus

import com.dormsign.app.core.network.arr
import com.dormsign.app.core.network.asObjOrNull
import com.dormsign.app.core.network.obj
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.core.network.str
import com.dormsign.app.data.CampusAiConfig
import com.dormsign.app.data.CampusCrypto
import com.dormsign.app.data.CampusScoreData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

object CampusAiClient {
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun analyzeScores(
        config: CampusAiConfig,
        scores: CampusScoreData
    ): String = withContext(Dispatchers.IO) {
        if (scores.items.isEmpty()) throw CampusException("暂无成绩数据可供分析")
        val apiKey = CampusCrypto.decrypt(config.encryptedApiKey)
        if (apiKey.isBlank()) throw CampusException("请先填写有效的 API Key")
        val base = config.baseUrl.trim().trimEnd('/')
        val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"

        val prompt = buildScorePrompt(scores)
        val body = buildJsonObject {
            put("model", JsonPrimitive(config.model.trim().ifBlank { "deepseek-chat" }))
            put("temperature", JsonPrimitive(0.4))
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", JsonPrimitive("system"))
                            put(
                                "content",
                                JsonPrimitive("你是一位务实的高校学业导师。请根据学生成绩单，用简洁清晰的中文输出：1) 整体表现与优势学科；2) 薄弱环节与拉低绩点的高学分课程；3) 下学期可执行的学习与选课建议。控制在 400 字左右，不要空话。")
                            )
                        }
                    )
                    add(
                        buildJsonObject {
                            put("role", JsonPrimitive("user"))
                            put("content", JsonPrimitive(prompt))
                        }
                    )
                }
            )
        }

        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody(JSON_TYPE))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    parseJsonObject(raw).obj("error")?.str("message")
                }.getOrNull()
                throw CampusException(errMsg?.takeIf { it.isNotBlank() } ?: "AI 接口请求失败 (HTTP ${resp.code})")
            }
            val json = parseJsonObject(raw)
            val content = json.arr("choices")
                ?.firstOrNull()
                ?.asObjOrNull()
                ?.obj("message")
                ?.str("content")
                ?.trim()
                .orEmpty()
            if (content.isBlank()) throw CampusException("AI 返回内容为空")
            content
        }
    }

    private fun buildScorePrompt(scores: CampusScoreData): String = buildString {
        val s = scores.summary
        appendLine("【成绩总览】已修门数=${s.courseCount}，总学分=${s.totalCredits}，官方GPA=${s.officialGpa}，平均成绩=${s.officialAvgScore}")
        appendLine("【课程明细（最近最多60门）】")
        scores.items.take(60).forEach { item ->
            appendLine("- ${item.semester} | ${item.courseName} | 成绩:${item.score} | 学分:${item.credit} | 绩点:${item.gradePoint} | ${item.courseType}")
        }
    }
}
