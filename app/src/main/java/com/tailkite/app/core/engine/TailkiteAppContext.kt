package com.tailkite.app.core.engine

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import libtailscale.AppContext
import org.json.JSONArray
import java.net.NetworkInterface
import java.util.Collections
import java.util.Locale

/**
 * 实现官方 libtailscale.AppContext 全部平台回调。
 * 为 Go 内核提供加密状态存储、网络接口列表、设备名与底层物理网络绑定能力。
 */
class TailkiteAppContext(private val context: Context) : AppContext {

    private val json = Json { encodeDefaults = true }

    private val encryptedPrefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "tailkite_libtailscale_state",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            context.getSharedPreferences("tailkite_libtailscale_state", Context.MODE_PRIVATE)
        }
    }

    override fun log(tag: String?, logLine: String?) {
        Log.d(tag ?: "libtailscale", logLine ?: "")
    }

    override fun encryptToPref(key: String?, value: String?) {
        if (key == null) return
        encryptedPrefs.edit().putString(key, value).commit()
    }

    override fun decryptFromPref(key: String?): String {
        if (key == null) return ""
        return encryptedPrefs.getString(key, "") ?: ""
    }

    override fun getStateStoreKeysJSON(): String {
        val prefix = "statestore-"
        val keys = encryptedPrefs.all.keys
            .filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix) }
        return JSONArray(keys).toString()
    }

    override fun getOSVersion(): String = Build.VERSION.RELEASE ?: "14"

    override fun getSDKInt(): Long = Build.VERSION.SDK_INT.toLong()

    override fun getDeviceName(): String {
        runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }

        val manu = Build.MANUFACTURER ?: "Android"
        var model = Build.MODEL ?: "Device"
        val idx = model.lowercase(Locale.getDefault()).indexOf(manu.lowercase(Locale.getDefault()))
        if (idx != -1) {
            model = model.substring(idx + manu.length).trim()
        }
        return "$manu $model".trim()
    }

    override fun getInstallSource(): String = "tailkite"

    override fun shouldUseGoogleDNSFallback(): Boolean = false

    override fun isChromeOS(): Boolean =
        context.packageManager.hasSystemFeature("android.hardware.type.pc")

    override fun isClientLoggingEnabled(): Boolean = false

    @Serializable
    private data class AddrJson(val ip: String, val prefixLen: Int)

    @Serializable
    private data class InterfaceJson(
        val name: String,
        val index: Int,
        val mtu: Int,
        val up: Boolean,
        val broadcast: Boolean,
        val loopback: Boolean,
        val pointToPoint: Boolean,
        val multicast: Boolean,
        val addrs: List<AddrJson>
    )

    override fun getInterfacesAsJson(): String {
        val interfaces = runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces())
        }.getOrDefault(emptyList())
        val out = ArrayList<InterfaceJson>(interfaces.size)
        for (nif in interfaces) {
            runCatching {
                val addrs = nif.interfaceAddresses.mapNotNull { ia ->
                    val host = ia.address?.hostAddress ?: return@mapNotNull null
                    AddrJson(ip = host, prefixLen = ia.networkPrefixLength.toInt())
                }
                out.add(
                    InterfaceJson(
                        name = nif.name,
                        index = nif.index,
                        mtu = nif.mtu,
                        up = nif.isUp,
                        broadcast = nif.supportsMulticast(),
                        loopback = nif.isLoopback,
                        pointToPoint = nif.isPointToPoint,
                        multicast = nif.supportsMulticast(),
                        addrs = addrs
                    )
                )
            }
        }
        return json.encodeToString(out)
    }

    override fun getSyspolicyStringValue(key: String?): String {
        throw NoSuchElementException("syspolicy not configured: $key")
    }

    override fun getSyspolicyBooleanValue(key: String?): Boolean {
        throw NoSuchElementException("syspolicy not configured: $key")
    }

    override fun getSyspolicyStringArrayJSONValue(key: String?): String {
        throw NoSuchElementException("syspolicy not configured: $key")
    }

    override fun hardwareAttestationKeySupported(): Boolean = false

    override fun hardwareAttestationKeyCreate(): String =
        throw UnsupportedOperationException("hardware attestation disabled")

    override fun hardwareAttestationKeyRelease(id: String?) = Unit

    override fun hardwareAttestationKeyPublic(id: String?): ByteArray = ByteArray(0)

    override fun hardwareAttestationKeySign(id: String?, data: ByteArray?): ByteArray = ByteArray(0)

    override fun hardwareAttestationKeyLoad(id: String?) = Unit

    override fun bindSocketToNetwork(fd: Int): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val physicalNetwork = cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps != null &&
                    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            } ?: cm.activeNetwork ?: return false
            ParcelFileDescriptor.adoptFd(fd).use { pfd ->
                physicalNetwork.bindSocket(pfd.fileDescriptor)
                pfd.detachFd()
            }
            true
        }.getOrDefault(false)
    }

    override fun getUserCACertsPEM(): ByteArray = ByteArray(0)
}
