package com.dormsign.app.core.campus

import android.util.Base64
import com.dormsign.app.core.network.boolVal
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.data.CampusSchoolConfig
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class CampusAuthClient(
    private val config: CampusSchoolConfig,
    private val noRedirectClient: OkHttpClient,
    private val cookieJar: CampusCookieJar
) {
    private val authHost: String = config.authServerUrl.toHttpUrl().host

    companion object {
        private const val AES_CHARS = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val secureRandom = SecureRandom()

        fun randomAesString(length: Int): String {
            val sb = StringBuilder(length)
            repeat(length) {
                sb.append(AES_CHARS[secureRandom.nextInt(AES_CHARS.length)])
            }
            return sb.toString()
        }

        fun encryptCasPassword(plainPassword: String, salt: String): String {
            val key = salt.trim()
            if (key.isEmpty()) return plainPassword
            val iv = randomAesString(16)
            val payload = randomAesString(64) + plainPassword
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
                IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
            )
            return Base64.encodeToString(cipher.doFinal(payload.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }

        private fun normalizeHttpsIfSameHost(url: String, baseUrl: String): String {
            val trimmed = url.trim()
            if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                return if (trimmed.startsWith("/")) "$baseUrl$trimmed" else "$baseUrl/$trimmed"
            }
            if (baseUrl.startsWith("https://") && trimmed.startsWith("http://")) {
                val baseHost = baseUrl.toHttpUrl().host
                val targetHost = runCatching { trimmed.toHttpUrl().host }.getOrNull()
                if (targetHost.equals(baseHost, ignoreCase = true)) {
                    return "https://" + trimmed.removePrefix("http://")
                }
            }
            return trimmed
        }
    }

    fun fetchLoginChallenge(): CasLoginChallenge {
        cookieJar.setCookie(
            host = authHost,
            name = "org.springframework.web.servlet.i18n.CookieLocaleResolver.LOCALE",
            value = "zh_CN"
        )
        val req = Request.Builder()
            .url("${config.authServerUrl}/authserver/login")
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .get()
            .build()

        val html = noRedirectClient.newCall(req).execute().use { resp ->
            if (resp.code == 502) throw CampusException("学校统一认证系统暂时繁忙 (502)，请稍后再试")
            if (!resp.isSuccessful) throw CampusException("获取统一认证登录页失败 (HTTP ${resp.code})")
            resp.body?.string().orEmpty()
        }

        val doc = Jsoup.parse(html)
        val salt = doc.selectFirst("#pwdEncryptSalt")?.attr("value").orEmpty()
            .ifBlank { Regex("""id="pwdEncryptSalt"\s+value="([^"]+)"""").find(html)?.groupValues?.getOrNull(1).orEmpty() }
        val execution = doc.selectFirst("input[name=execution]")?.attr("value").orEmpty()
            .ifBlank { Regex("""name="execution"\s+value="([^"]+)"""").find(html)?.groupValues?.getOrNull(1).orEmpty() }

        if (salt.isBlank() || execution.isBlank()) {
            throw CampusException("未能解析统一认证加密参数，学校登录页可能已变更")
        }
        return CasLoginChallenge(salt = salt, execution = execution)
    }

    fun checkNeedCaptcha(usercode: String): Boolean {
        val url = "${config.authServerUrl}/authserver/checkNeedCaptcha.htl?username=" +
            "${URLEncoder.encode(usercode, "UTF-8")}&_=${System.currentTimeMillis()}"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", "${config.authServerUrl}/authserver/login")
            .get()
            .build()
        return runCatching {
            noRedirectClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val raw = resp.body?.string().orEmpty()
                parseJsonObject(raw).boolVal("isNeed") == true
            }
        }.getOrDefault(false)
    }

    fun fetchCaptchaImageBytes(): ByteArray {
        val url = "${config.authServerUrl}/authserver/getCaptcha.htl?${System.currentTimeMillis()}"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", "${config.authServerUrl}/authserver/login")
            .get()
            .build()
        return noRedirectClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw CampusException("获取图形验证码失败 (HTTP ${resp.code})")
            resp.body?.bytes() ?: throw CampusException("验证码图片为空")
        }
    }

    fun loginCas(
        usercode: String,
        plainPassword: String,
        captcha: String = "",
        existingChallenge: CasLoginChallenge? = null
    ) {
        val challenge = existingChallenge ?: run {
            cookieJar.clearHost(authHost)
            fetchLoginChallenge()
        }

        if (captcha.isBlank() && checkNeedCaptcha(usercode)) {
            val img = fetchCaptchaImageBytes()
            throw CampusCaptchaRequiredException(img, challenge)
        }

        val encryptedPassword = encryptCasPassword(plainPassword, challenge.salt)
        val body = FormBody.Builder()
            .add("username", usercode.trim())
            .add("password", encryptedPassword)
            .add("captcha", captcha.trim())
            .add("_eventId", "submit")
            .add("cllt", "userNameLogin")
            .add("dllt", "generalLogin")
            .add("lt", "")
            .add("execution", challenge.execution)
            .build()

        val loginUrl = "${config.authServerUrl}/authserver/login"
        val req = Request.Builder()
            .url(loginUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Origin", config.authServerUrl)
            .header("Referer", loginUrl)
            .post(body)
            .build()

        var nextUrl: String?
        noRedirectClient.newCall(req).execute().use { resp ->
            val code = resp.code
            val location = resp.header("Location")
            if (code in 300..399 && !location.isNullOrBlank()) {
                nextUrl = normalizeHttpsIfSameHost(location, config.authServerUrl)
            } else {
                val html = resp.body?.string().orEmpty()
                if (code == 502) throw CampusException("学校统一认证系统不稳定 (502)，请稍后再试")
                if (html.contains("图形动态码错误") || html.contains("验证码")) {
                    val freshChallenge = runCatching { fetchLoginChallenge() }.getOrDefault(challenge)
                    val img = runCatching { fetchCaptchaImageBytes() }.getOrNull()
                    if (img != null) {
                        throw CampusCaptchaRequiredException(img, freshChallenge, "验证码错误，请重新输入")
                    }
                    throw CampusException("失败次数过多，请先在浏览器完成一次统一认证验证后再试")
                }
                val errMsg = extractCasLoginError(html)
                throw CampusException(errMsg)
            }
        }

        // 动态跟踪重定向链，直到到达最终页面或已获取 CASTGC，不再硬编码跳数
        var hops = 0
        var referer = loginUrl
        while (!nextUrl.isNullOrBlank() && hops < 10) {
            hops++
            val target = nextUrl!!
            nextUrl = null
            val stepReq = Request.Builder()
                .url(target)
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", referer)
                .get()
                .build()
            val stepResult = runCatching {
                noRedirectClient.newCall(stepReq).execute().use { resp ->
                    val loc = resp.header("Location")
                    if (resp.code in 300..399 && !loc.isNullOrBlank()) {
                        normalizeHttpsIfSameHost(loc, config.authServerUrl)
                    } else {
                        null
                    }
                }
            }
            if (stepResult.isFailure) {
                // 若重定向链后段目标页偶发超时，但已拿到有效 CASTGC，则视为 CAS 登录成功
                if (cookieJar.hasCookie(authHost, "CASTGC") || cookieJar.hasCookie(authHost, "happyVoyage")) {
                    break
                }
                throw CampusException("统一认证跳转超时，请稍后重试", stepResult.exceptionOrNull())
            }
            referer = target
            nextUrl = stepResult.getOrNull()
        }

        if (!cookieJar.hasCookie(authHost, "CASTGC") && !cookieJar.hasCookie(authHost, "happyVoyage")) {
            throw CampusException("统一认证未返回有效登录凭证，请检查账号密码")
        }
    }

    fun requestServiceTicket(targetServiceUrl: String): String? {
        val encoded = URLEncoder.encode(targetServiceUrl, "UTF-8")
        val url = "${config.authServerUrl}/authserver/login?service=$encoded"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", targetServiceUrl)
            .get()
            .build()

        return noRedirectClient.newCall(req).execute().use { resp ->
            if (resp.code !in 300..399) return@use null
            val location = resp.header("Location").orEmpty()
            Regex("""[?&]ticket=([^&\s]+)""").find(location)?.groupValues?.getOrNull(1)
        }
    }

    private fun extractCasLoginError(html: String): String {
        val known = listOf(
            "该账号非常用账号或用户名密码有误" to "统一认证账号或密码错误",
            "您提供的用户名或者密码有误" to "统一认证账号或密码错误",
            "登录凭证不可用" to "登录凭证已失效，请重试",
            "账号已被锁定" to "错误次数过多，账号已暂时锁定"
        )
        known.firstOrNull { html.contains(it.first) }?.let { return it.second }

        val doc = Jsoup.parse(html)
        val tip = doc.selectFirst("#showErrorTip, #msg, .auth_error, .login-error")?.text()?.trim().orEmpty()
        return tip.ifBlank { "统一认证登录失败，请检查学号与密码" }
    }
}
