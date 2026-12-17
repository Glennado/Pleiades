package com.dormsign.app.core.protocol

import android.content.Context
import android.util.Base64
import com.dormsign.app.core.network.ChaoxingException
import com.dormsign.app.core.network.MemoryCookieJar
import com.dormsign.app.core.network.arr
import com.dormsign.app.core.network.asObjOrNull
import com.dormsign.app.core.network.boolVal
import com.dormsign.app.core.network.ensureOkBody
import com.dormsign.app.core.network.intVal
import com.dormsign.app.core.network.obj
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.core.network.str
import com.dormsign.app.data.AppStore
import com.dormsign.app.data.DormAccount
import com.dormsign.app.data.SchoolOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class ChaoxingClientManager(
    private val context: Context,
    private val store: AppStore
) {
    private val sessions = ConcurrentHashMap<String, ChaoxingSession>()

    companion object {
        private const val TRANSFER_KEY = "u2oh6Vu^HWe4_AES"
        private val URL_LOGIN = "https://passport2.chaoxing.com/fanyalogin".toHttpUrl()
        private val URL_USER_INFO =
            "https://sso.chaoxing.com/apis/login/userLogin4Uname.do".toHttpUrl()

        fun encryptAes(plain: String): String {
            val keyBytes = TRANSFER_KEY.toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(keyBytes))
            return Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }
    }

    fun getSession(phone: String): ChaoxingSession? {
        val account = store.current.accounts.firstOrNull { it.phone == phone } ?: return null
        return sessions.compute(phone) { _, existing ->
            if (existing != null) {
                existing.account = account
                existing
            } else {
                ChaoxingSession(
                    account = account,
                    cookieJar = MemoryCookieJar(account.cookies),
                    reloginHandler = { s -> reLoginSession(s) }
                )
            }
        }
    }

    fun getPrimarySession(): ChaoxingSession? =
        store.current.primaryAccount?.let { getSession(it.phone) }

    fun evictSession(phone: String) {
        sessions.remove(phone)
    }

    suspend fun loginAndSave(
        phone: String,
        plainPassword: String,
        asPrimary: Boolean = false
    ): DormAccount = withContext(Dispatchers.IO) {
        val trimmedPhone = phone.trim()
        if (trimmedPhone.isEmpty()) throw ChaoxingException("手机号不能为空")
        if (plainPassword.length !in 8..16) throw ChaoxingException("密码长度应为 8~16 位")

        val existing = store.current.accounts.firstOrNull { it.phone == trimmedPhone }
        val isPrimary = asPrimary || existing?.isPrimary == true || store.current.accounts.isEmpty()
        val encryptedPwd = encryptAes(plainPassword)
        val draft = existing?.copy(encryptedPassword = encryptedPwd, isPrimary = isPrimary)
            ?: DormAccount(
                phone = trimmedPhone,
                encryptedPassword = encryptedPwd,
                deviceCode = DeviceFingerprint.randomDeviceCode(),
                uniqueId = DeviceFingerprint.randomUniqueId(),
                deviceModel = if (isPrimary) DeviceFingerprint.localDeviceModel() else DeviceFingerprint.randomDeviceModel(),
                isPrimary = isPrimary,
                isAutoSignEnabled = true
            )

        val cookieJar = MemoryCookieJar()
        val session = ChaoxingSession(
            account = draft,
            cookieJar = cookieJar,
            reloginHandler = { s -> reLoginSession(s) }
        )

        performLogin(session, trimmedPhone, encryptedPwd)
        val refreshed = fetchUserInfo(session)
        store.upsertAccount(refreshed)
        session.account = refreshed
        sessions[trimmedPhone] = session
        refreshed
    }

    suspend fun refreshSessionInfo(phone: String): DormAccount = withContext(Dispatchers.IO) {
        val session = getSession(phone) ?: throw ChaoxingException("账号不存在")
        val updated = runCatching { fetchUserInfo(session) }.getOrElse {
            if (!reLoginSession(session)) throw it
            fetchUserInfo(session)
        }
        store.upsertAccount(updated)
        session.account = updated
        updated
    }

    suspend fun updateSchoolFid(phone: String, fid: Int) {
        val session = getSession(phone) ?: return
        session.cookieJar.updateFid(fid)
        val next = session.account.copy(
            fid = fid,
            cookies = session.cookieJar.exportCookies()
        )
        session.account = next
        store.upsertAccount(next)
    }

    suspend fun rotateDeviceCode(phone: String): String {
        val newCode = DeviceFingerprint.randomDeviceCode()
        val account = store.current.accounts.firstOrNull { it.phone == phone } ?: return newCode
        val updated = account.copy(deviceCode = newCode)
        store.upsertAccount(updated)
        sessions[phone]?.account = updated
        return newCode
    }

    private suspend fun reLoginSession(session: ChaoxingSession): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            performLogin(session, session.account.phone, session.account.encryptedPassword)
            val refreshed = fetchUserInfo(session)
            session.account = refreshed
            store.upsertAccount(refreshed)
            true
        }.getOrDefault(false)
    }

    private fun performLogin(session: ChaoxingSession, phone: String, encryptedPassword: String) {
        val uname = encryptAes(phone)
        val body = FormBody.Builder()
            .addEncoded("fid", "-1")
            .addEncoded("uname", uname.replace("+", "%2B"))
            .addEncoded(
                "password",
                encryptedPassword.replace("+", "%2B").replace("%20", "%2B").replace(" ", "%2B")
            )
            .addEncoded("refer", "https%3A%2F%2Fi.chaoxing.com")
            .addEncoded("t", "true")
            .addEncoded("forbidotherlogin", "0")
            .addEncoded("validate", "")
            .addEncoded("doubleFactorLogin", "0")
            .addEncoded("independentId", "0")
            .addEncoded("independentNameId", "0")
            .build()

        val request = Request.Builder().url(URL_LOGIN).post(body).build()
        session.newCall(request).execute().use { response ->
            val raw = response.ensureOkBody()
            val json = parseJsonObject(raw)
            if (json.boolVal("status") != true) {
                throw ChaoxingException(json.str("msg2")?.ifBlank { null } ?: "账号或密码错误")
            }
        }
    }

    private fun fetchUserInfo(session: ChaoxingSession): DormAccount {
        val reqBuilder = Request.Builder().url(URL_USER_INFO)
        val encryptedDevice = runCatching {
            DeviceFingerprint.buildEncryptedDeviceInfo(context, session.account.deviceModel)
        }.getOrNull()

        if (encryptedDevice != null) {
            reqBuilder.post(FormBody.Builder().add("data", encryptedDevice).build())
        } else {
            reqBuilder.get()
        }

        return session.newCall(reqBuilder.build()).execute().use { response ->
            val raw = response.ensureOkBody()
            val msg = parseJsonObject(raw).obj("msg")
                ?: throw ChaoxingException("获取用户信息失败，请重新登录")

            val uid = msg.intVal("uid") ?: throw ChaoxingException("用户信息缺少 uid")
            val puid = msg.intVal("puid") ?: uid
            val defaultFid = msg.intVal("fid") ?: 0
            val name = msg.str("name").orEmpty()
            val imPwd = msg.obj("accountInfo")?.obj("imAccount")?.str("password").orEmpty()
            val clientId = msg.str("clientId")?.takeIf { it.isNotBlank() }

            val schoolMap = linkedMapOf<Int, String>()
            schoolMap[defaultFid] = msg.str("schoolname")?.takeIf { it.isNotBlank() } ?: "默认单位"
            msg.arr("unitConfigInfos")?.forEach { elem ->
                val obj = elem.asObjOrNull() ?: return@forEach
                val fid = obj.intVal("fid") ?: return@forEach
                val schoolName = obj.str("schoolname")?.takeIf { it.isNotBlank() } ?: "未知单位"
                if (fid !in schoolMap || schoolMap[fid] == "未知单位") {
                    schoolMap[fid] = schoolName
                }
            }
            val schools = schoolMap.map { SchoolOption(it.key, it.value) }
            val chosenFid = session.account.fid.takeIf { f -> schools.any { it.fid == f } } ?: defaultFid
            session.cookieJar.updateFid(chosenFid)

            session.account.copy(
                name = name,
                uid = uid,
                puid = puid,
                fid = chosenFid,
                imPassword = imPwd,
                clientId = clientId,
                schools = schools,
                cookies = session.cookieJar.exportCookies()
            )
        }
    }
}
