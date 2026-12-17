package com.dormsign.app.core.protocol

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.media.MediaDrm
import android.os.Build
import android.provider.Settings
import android.util.Base64
import com.dormsign.app.core.network.parseJsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher

object DeviceFingerprint {
    private const val DEVICE_INFO_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQC79d8Ot0hCbxxSISC6x8SCwTBspFSzlLKHJUYqoFNu1TSRaw4hEYkOnvEaL1VyoxV6HXcDrzwYvaFZaZaPQPFnfCHZy5dQwxcmifgSHqS+oKXw40Ys4cVIqnU5d90S7EWSRdBglX489jlqVaNcQSkDx2TYmC+DbAq9FV/BU09ISQIDAQAB"
    private const val RSA_PLAIN_BLOCK_SIZE = 117
    private const val UA_SCHILD_SALT = "ipL\$TkeiEmfy1gTXb2XHrdLN0a@7c^vu"
    private const val CHAOXING_PACKAGE = "com.chaoxing.mobile"
    private const val DEFAULT_APP_VER = "6.7.5"
    private const val DEFAULT_VER_CODE = "10941"
    private const val DEFAULT_API_VER = "314"
    private const val DEFAULT_SIGNATURE =
        "1e27068798b6697821abbeb44a17da5483c4fb7fad7b9ce7890465ed04d0cbe0"

    private val commonModels = listOf(
        "V2324A", "V2415A", "V2405A", "V2307A", "V2408A",
        "ALN-AL00", "BRA-AL00", "PGT-AN00", "BVL-AN00", "MAA-AN00",
        "PFEM10", "PGEM10", "PKB110", "PJE110", "PJZ110",
        "SM-S9180", "SM-S9280", "23127PN0CC", "24129PN74C", "2410DPN6CC",
        "23113RKC6C", "24117RK2CC", "2407FRK8EC", "NE2210", "PHB110"
    )

    fun localDeviceModel(): String =
        Build.MODEL.filter { it.code in 0x20..0x7E }.ifBlank { "Android" }

    fun randomDeviceModel(): String = commonModels.random()

    fun randomUniqueId(): String = UUID.randomUUID().toString().replace("-", "")

    fun randomDeviceCode(): String {
        val raw = MessageDigest.getInstance("SHA-256").digest(
            (randomUniqueId() + randomUniqueId()).toByteArray(Charsets.UTF_8)
        )
        return Base64.encodeToString(raw + raw, Base64.NO_WRAP)
    }

    fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun sha256Hex(input: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input)
            .joinToString("") { "%02x".format(it) }

    fun buildUserAgent(uniqueId: String, deviceModel: String): String {
        val model = deviceModel.ifBlank { localDeviceModel() }
        val httpAgent = systemHttpAgentTemplate().replace("{model}", model)
        val core = "(device:$model) Language/zh_CN $CHAOXING_PACKAGE/" +
            "ChaoXingStudy_3_${DEFAULT_APP_VER}_android_phone_${DEFAULT_VER_CODE}_$DEFAULT_API_VER (@Kalimdor)_$uniqueId"
        val schild = md5Hex("(schild:$UA_SCHILD_SALT) $core")
        return "$httpAgent (schild:$schild) $core"
    }

    private fun systemHttpAgentTemplate(): String {
        val fallback = "Dalvik/2.1.0 (Linux; U; Android ${Build.VERSION.RELEASE}; {model} Build/${Build.ID})"
        val agent = System.getProperty("http.agent", "").orEmpty()
        if (agent.isBlank() || agent.any { it.code !in 0x20..0x7E }) return fallback
        val model = localDeviceModel()
        val regex = Regex("(Android [^;)]*;\\s*)${Regex.escape(model)}(\\s+Build/)")
        if (!regex.containsMatchIn(agent)) return fallback
        return agent.replace(regex) { m -> m.groupValues[1] + "{model}" + m.groupValues[2] }
    }

    @SuppressLint("HardwareIds")
    fun buildEncryptedDeviceInfo(context: Context, deviceModel: String? = null): String {
        val packageInfo = runCatching {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    CHAOXING_PACKAGE,
                    PackageManager.PackageInfoFlags.of(flags.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(CHAOXING_PACKAGE, flags)
            }
        }.getOrNull()

        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val deviceUniqueId = sha256Hex("$CHAOXING_PACKAGE:$androidId:${Build.FINGERPRINT}".toByteArray())
        val metrics = context.resources.displayMetrics
        val resolvedModel = deviceModel?.takeIf { it.isNotBlank() } ?: localDeviceModel()

        val payload = buildJsonObject {
            put("deviceUniqueId", deviceUniqueId)
            put("cdid", deviceUniqueId)
            put("device_id", deviceUniqueId)
            put("android_id", androidId)
            put("mediaDrmId", getMediaDrmId())
            put("oaid", "")
            put("platform", "android")
            put("os_name", "android")
            put("os_ver", Build.VERSION.RELEASE.orEmpty())
            put("os_lang", Locale.getDefault().toLanguageTag())
            put("brand", Build.BRAND.orEmpty())
            put("board", Build.BOARD.orEmpty())
            put("hardware", Build.HARDWARE.orEmpty())
            put("model", resolvedModel)
            put("cpu_ar", Build.SUPPORTED_ABIS.joinToString(","))
            put("app_name", CHAOXING_PACKAGE)
            put("app_ver", packageInfo?.versionName ?: DEFAULT_APP_VER)
            put(
                "versionCode",
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    packageInfo?.longVersionCode?.toString()
                } else {
                    @Suppress("DEPRECATION")
                    packageInfo?.versionCode?.toString()
                } ?: DEFAULT_VER_CODE
            )
            put("signatures", packageInfo?.let { getSignatureDigest(it) } ?: DEFAULT_SIGNATURE)
            put("resolution", "${metrics.widthPixels}*${metrics.heightPixels}")
            put("dpi", metrics.density.toString())
            put("time_stamp", System.currentTimeMillis())
        }.toString()

        return encryptByRsa(payload.toByteArray(Charsets.UTF_8))
    }

    fun decryptClientId(clientId: String): JsonObject? = runCatching {
        val encrypted = Base64.decode(clientId, Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(Base64.decode(DEVICE_INFO_PUBLIC_KEY, Base64.DEFAULT))) as RSAPublicKey
        val blockSize = (publicKey.modulus.bitLength() + 7) / 8
        val output = ByteArrayOutputStream()
        for (offset in encrypted.indices step blockSize) {
            val block = BigInteger(1, encrypted.copyOfRange(offset, offset + blockSize))
                .modPow(publicKey.publicExponent, publicKey.modulus)
                .toByteArray()
                .toFixedBlock(blockSize)
            if (block.size <= 2 || block[0] != 0.toByte() || block[1] != 1.toByte()) return null
            val sep = (2 until block.size).firstOrNull { block[it] == 0.toByte() } ?: return null
            output.write(block, sep + 1, block.size - sep - 1)
        }
        parseJsonObject(output.toString(Charsets.UTF_8.name()))
    }.getOrNull()

    private fun encryptByRsa(plain: ByteArray): String {
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(Base64.decode(DEVICE_INFO_PUBLIC_KEY, Base64.DEFAULT)))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val output = ByteArrayOutputStream()
        for (offset in plain.indices step RSA_PLAIN_BLOCK_SIZE) {
            val len = minOf(RSA_PLAIN_BLOCK_SIZE, plain.size - offset)
            output.write(cipher.doFinal(plain, offset, len))
        }
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }

    private fun getMediaDrmId(): String = runCatching {
        val widevineUuid = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)
        val drm = MediaDrm(widevineUuid)
        try {
            Base64.encodeToString(
                drm.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID),
                Base64.NO_WRAP
            )
        } finally {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                drm.close()
            } else {
                @Suppress("DEPRECATION")
                drm.release()
            }
        }
    }.getOrDefault("")

    private fun getSignatureDigest(info: PackageInfo): String {
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return DEFAULT_SIGNATURE
        return signers.joinToString(",") { sha256Hex(it.toByteArray()) }
    }

    private fun ByteArray.toFixedBlock(size: Int): ByteArray = when {
        this.size == size -> this
        this.size == size + 1 && this[0] == 0.toByte() -> copyOfRange(1, this.size)
        this.size < size -> ByteArray(size - this.size) + this
        else -> error("Invalid RSA block size")
    }
}
