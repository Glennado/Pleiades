package com.dormsign.app.core.network

import com.dormsign.app.data.StoredCookie
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

open class ChaoxingException(message: String, cause: Throwable? = null) : Exception(message, cause)

fun HttpUrl.toOriginSignHost(): HttpUrl =
    if (host == ChaoxingRouteInterceptor.HOST_DATA_XXT) {
        newBuilder().host(ChaoxingRouteInterceptor.HOST_ORIGIN).build()
    } else {
        this
    }

object ChaoxingRouteInterceptor : Interceptor {
    const val HOST_ORIGIN = "mobilelearn.chaoxing.com"
    const val HOST_DATA_XXT = "data-xxt.aichaoxing.com"

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val routedRequest = when (request.url.host) {
            HOST_DATA_XXT -> request.newBuilder().header("Host", HOST_ORIGIN).build()
            HOST_ORIGIN -> request.newBuilder()
                .url(request.url.newBuilder().host(HOST_DATA_XXT).build())
                .header("Host", HOST_ORIGIN)
                .build()
            else -> return chain.proceed(request)
        }
        val fallbackRequest = request.newBuilder()
            .url(request.url.toOriginSignHost())
            .removeHeader("Host")
            .build()

        val result = runCatching { chain.proceed(routedRequest) }
        val failure = result.exceptionOrNull()
        if (failure != null) {
            if (failure !is IOException || chain.call().isCanceled()) throw failure
            return chain.proceed(fallbackRequest)
        }
        val response = result.getOrThrow()
        if (response.code == 404) {
            response.close()
            return chain.proceed(fallbackRequest)
        }
        return response
    }
}

class MemoryCookieJar(initialCookies: List<StoredCookie> = emptyList()) : CookieJar {
    private val hostStore = ConcurrentHashMap<String, List<Cookie>>()

    @Volatile
    private var chaoxingSession: List<Cookie> = initialCookies.map {
        Cookie.Builder()
            .name(it.name)
            .value(it.value)
            .domain(it.host.ifBlank { "chaoxing.com" })
            .build()
    }

    private fun canonicalHost(host: String): String =
        if (host == ChaoxingRouteInterceptor.HOST_DATA_XXT) ChaoxingRouteInterceptor.HOST_ORIGIN else host

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        if (url.host.endsWith("chaoxing.com") && url.encodedPath == "/fanyalogin") {
            chaoxingSession = cookies.toList()
            return
        }
        if (url.encodedPath == "/apis/login/userLogin4Uname.do") {
            val map = chaoxingSession.associateBy { it.name }.toMutableMap()
            cookies.forEach { map[it.name] = it }
            chaoxingSession = map.values.toList()
            return
        }
        val host = canonicalHost(url.host)
        val merged = hostStore[host].orEmpty().associateBy { it.name }.toMutableMap()
        cookies.forEach { merged[it.name] = it }
        hostStore[host] = merged.values.toList()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val host = canonicalHost(url.host)
        val hostCookies = hostStore[host].orEmpty()
        if (!url.host.endsWith("chaoxing.com") && host != ChaoxingRouteInterceptor.HOST_ORIGIN) {
            return hostCookies
        }
        val merged = chaoxingSession.associateBy { it.name }.toMutableMap()
        hostCookies.forEach { merged[it.name] = it }
        return merged.values.toList()
    }

    fun updateFid(fid: Int) {
        if (chaoxingSession.none { it.name == "fid" }) return
        chaoxingSession = chaoxingSession.map { c ->
            if (c.name == "fid") {
                Cookie.Builder()
                    .name(c.name)
                    .value(fid.toString())
                    .domain(c.domain)
                    .path(c.path)
                    .build()
            } else {
                c
            }
        }
    }

    fun exportCookies(): List<StoredCookie> =
        chaoxingSession.map { StoredCookie(host = it.domain, name = it.name, value = it.value) }
}

val AppJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
}

fun Response.ensureOkBody(): String {
    if (!isSuccessful && code != 302) {
        throw ChaoxingException("网络请求失败 (HTTP $code)")
    }
    return body?.string() ?: ""
}

fun parseJsonObject(raw: String): JsonObject =
    runCatching { AppJson.parseToJsonElement(raw).jsonObject }
        .getOrElse { throw ChaoxingException("返回数据不是有效 JSON", it) }

fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.let { if (it.isString) it.content else it.content.takeIf { s -> s != "null" } }

fun JsonObject.intVal(key: String): Int? =
    (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.content.toIntOrNull() }

fun JsonObject.longVal(key: String): Long? =
    (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.content.toLongOrNull() }

fun JsonObject.doubleVal(key: String): Double? =
    (this[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }

fun JsonObject.boolVal(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.content.toBooleanStrictOrNull() }

fun JsonObject.obj(key: String): JsonObject? =
    this[key]?.takeIf { it is JsonObject }?.jsonObject

fun JsonObject.arr(key: String): JsonArray? =
    this[key]?.takeIf { it is JsonArray }?.jsonArray

fun JsonElement.asObjOrNull(): JsonObject? = this as? JsonObject
