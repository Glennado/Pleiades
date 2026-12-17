package com.dormsign.app.core.im

import android.content.Context
import com.dormsign.app.core.network.intVal
import com.dormsign.app.core.network.longVal
import com.dormsign.app.core.network.obj
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.core.network.str
import com.dormsign.app.core.protocol.SignActivityInfo
import com.dormsign.app.core.protocol.SignType
import com.hyphenate.EMCallBack
import com.hyphenate.EMConnectionListener
import com.hyphenate.EMError
import com.hyphenate.EMMessageListener
import com.hyphenate.chat.EMClient
import com.hyphenate.chat.EMMessage
import com.hyphenate.chat.EMOptions
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class ImEvent {
    data class SignArrived(val activity: SignActivityInfo) : ImEvent()
    data class KickedOffline(val reason: String) : ImEvent()
}

object ChaoxingImManager {
    private const val EASEMOB_APP_KEY = "cx-dev#cxstudy"
    private val IM_DES_KEY = "SL2(M/eD".toByteArray(Charsets.UTF_8)

    private val _events = MutableSharedFlow<ImEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<ImEvent> = _events.asSharedFlow()

    private val _connectionState = MutableStateFlow("未连接")
    val connectionState: StateFlow<String> = _connectionState.asStateFlow()

    @Volatile
    private var isInitialized = false

    @Volatile
    private var isListenersRegistered = false

    private val messageListener = EMMessageListener { messages ->
        messages.forEach { handleIncoming(it) }
    }

    private val connectionListener = object : EMConnectionListener {
        override fun onConnected() {
            _connectionState.value = "环信已连接"
        }

        override fun onDisconnected(errorCode: Int) {
            if (errorCode == EMError.USER_LOGIN_ANOTHER_DEVICE || errorCode == 206) {
                _connectionState.value = "被官方学习通挤下线"
                _events.tryEmit(ImEvent.KickedOffline("环信连接已被另一端（如官方学习通）顶下线，已由课表轮询兜底"))
            } else {
                _connectionState.value = "已断开 ($errorCode)"
            }
        }
    }

    fun resolveImPassword(encrypted: String): String {
        if (encrypted.length < 16) return encrypted
        return runCatching {
            val bytes = encrypted.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            @Suppress("GetInstance")
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(IM_DES_KEY, "DES"))
            String(cipher.doFinal(bytes), Charsets.UTF_8)
        }.getOrElse { encrypted }
    }

    fun ensureInit(context: Context) {
        if (isInitialized) return
        synchronized(this) {
            if (isInitialized) return
            val options = EMOptions().apply {
                appKey = EASEMOB_APP_KEY
                requireAck = true
                requireDeliveryAck = false
                setAutoDownloadThumbnail(false)
                isDeleteMessagesAsExitGroup = true
                autoLogin = false
            }
            EMClient.getInstance().init(context.applicationContext, options)
            registerListeners()
            isInitialized = true
        }
    }

    suspend fun login(context: Context, uid: Int, encryptedImPwd: String) {
        ensureInit(context)
        val username = uid.toString()
        val password = resolveImPassword(encryptedImPwd)
        val client = EMClient.getInstance()
        if (client.isLoggedIn && client.currentUser == username) {
            registerListeners()
            _connectionState.value = "环信已连接"
            return
        }
        if (client.isLoggedIn) {
            runCatching { client.logout(false) }
        }
        _connectionState.value = "正在连接环信..."
        suspendCancellableCoroutine<Unit> { cont ->
            client.login(username, password, object : EMCallBack {
                override fun onSuccess() {
                    registerListeners()
                    _connectionState.value = "环信已连接"
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onError(code: Int, error: String?) {
                    _connectionState.value = "连接失败 ($code)"
                    if (cont.isActive) {
                        cont.resumeWithException(IllegalStateException("环信登录失败[$code]: ${error ?: "未知错误"}"))
                    }
                }
            })
        }
    }

    fun logout() {
        if (!isInitialized) return
        runCatching {
            val client = EMClient.getInstance()
            if (client.isLoggedIn) client.logout(false)
        }
        _connectionState.value = "未连接"
    }

    private fun registerListeners() {
        synchronized(this) {
            if (isListenersRegistered) return
            val client = EMClient.getInstance()
            client.chatManager().addMessageListener(messageListener)
            client.addConnectionListener(connectionListener)
            isListenersRegistered = true
        }
    }

    private fun handleIncoming(message: EMMessage) {
        if (message.direct() != EMMessage.Direct.RECEIVE) return
        val attachRaw = message.ext()?.get("attachment") ?: return
        val jsonStr = when (attachRaw) {
            is JSONObject -> attachRaw.toString()
            is Map<*, *> -> runCatching {
                JSONObject(attachRaw.entries.associate { it.key.toString() to it.value }).toString()
            }.getOrNull() ?: return
            is String -> attachRaw
            else -> return
        }
        val attach = runCatching { parseJsonObject(jsonStr) }.getOrNull() ?: return
        if (attach.intVal("attachmentType") != 15) return
        val signInfo = attach.obj("att_chat_course") ?: return
        val activeId = signInfo.longVal("aid")?.takeIf { it > 0L } ?: return
        val atype = signInfo.intVal("atype") ?: return
        if (atype != 2 && atype != 74) return

        val courseInfo = signInfo.obj("courseInfo")
        val typeName = signInfo.str("atypeName").orEmpty()
        val chatId = message.to?.substringBefore("@")?.toLongOrNull()
        val activity = SignActivityInfo(
            activeId = activeId,
            classId = courseInfo?.intVal("classid") ?: 0,
            courseId = courseInfo?.longVal("courseid") ?: 0L,
            courseName = courseInfo?.str("coursename").orEmpty().ifBlank { "群聊签到" },
            title = signInfo.str("title").orEmpty().ifBlank { typeName.ifBlank { "新签到" } },
            signType = SignType.fromTypeName(typeName),
            startTime = System.currentTimeMillis(),
            endTime = null,
            status = 1,
            userStatus = 0,
            extContent = "",
            isOldSignVersion = courseInfo == null,
            chatId = chatId
        )
        _events.tryEmit(ImEvent.SignArrived(activity))
    }
}
