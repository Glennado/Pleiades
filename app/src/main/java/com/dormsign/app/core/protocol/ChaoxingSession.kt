package com.dormsign.app.core.protocol

import com.dormsign.app.core.network.ChaoxingRouteInterceptor
import com.dormsign.app.core.network.MemoryCookieJar
import com.dormsign.app.data.DormAccount
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class ChaoxingSession(
    @Volatile var account: DormAccount,
    val cookieJar: MemoryCookieJar,
    private val reloginHandler: suspend (ChaoxingSession) -> Boolean
) {
    val userAgent: String
        get() = DeviceFingerprint.buildUserAgent(account.uniqueId, account.deviceModel)

    @Volatile
    var cloudToken: String? = null

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val req = chain.request()
            val finalReq = if (req.header("User-Agent") == null) {
                req.newBuilder().header("User-Agent", userAgent).build()
            } else {
                req
            }
            chain.proceed(finalReq)
        }
        .addInterceptor(ChaoxingRouteInterceptor)
        .build()

    fun newCall(request: Request): Call = okHttpClient.newCall(request)

    suspend fun reLogin(): Boolean = reloginHandler(this)

    val phone: String get() = account.phone
    val name: String get() = account.name.ifBlank { account.phone }
    val puid: Int get() = account.puid
    val uid: Int get() = account.uid
    val fid: Int get() = account.fid
    val deviceCode: String get() = account.deviceCode
    val clientId: String? get() = account.clientId
}
