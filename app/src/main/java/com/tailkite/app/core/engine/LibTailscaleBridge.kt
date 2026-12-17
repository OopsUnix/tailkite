package com.tailkite.app.core.engine

import android.content.Context
import android.util.Log
import com.tailkite.app.model.RoutePolicy
import libtailscale.Application
import libtailscale.InputStream
import libtailscale.Libtailscale
import libtailscale.NotificationCallback
import libtailscale.NotificationManager
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * 真实 Tailscale Go 内核（libtailscale.aar）桥接层。
 * 负责初始化全局 Go Application 实例、进程内 LocalAPI 调用、ipn.Notify 订阅及链路策略下发。
 */
object LibTailscaleBridge {

    const val IS_NATIVE_AAR_AVAILABLE: Boolean = true
    private const val TAG = "LibTailscaleBridge"

    private val appRef = AtomicReference<Application?>(null)

    fun ensureStarted(context: Context): Application {
        appRef.get()?.let { return it }
        synchronized(this) {
            appRef.get()?.let { return it }
            val appCtx = TailkiteAppContext(context.applicationContext)
            val dataDir = context.filesDir.absolutePath
            val directFileRoot = context.cacheDir.absolutePath
            val started = Libtailscale.start(dataDir, directFileRoot, false, appCtx)
            appRef.set(started)
            Log.i(TAG, "libtailscale Go kernel started (dataDir=$dataDir)")
            return started
        }
    }

    fun getAppOrNull(): Application? = appRef.get()

    fun callLocalApi(
        method: String,
        endpoint: String,
        bodyJson: String? = null,
        timeoutMillis: Long = 10_000L
    ): Result<Pair<Int, String>> = runCatching {
        val app = appRef.get() ?: throw IllegalStateException("libtailscale 尚未初始化")
        val normalizedEndpoint = if (endpoint.startsWith("/localapi/v0/")) {
            endpoint
        } else {
            "/localapi/v0/${endpoint.trimStart('/')}"
        }
        val bodyStream: InputStream? = bodyJson?.let { ByteArrayLibInputStream(it.toByteArray(Charsets.UTF_8)) }
        val response = app.callLocalAPI(timeoutMillis, method, normalizedEndpoint, bodyStream)
        val status = response.statusCode().toInt()
        val bytes = response.bodyBytes() ?: ByteArray(0)
        val text = String(bytes, Charsets.UTF_8)
        status to text
    }

    fun watchNotifications(mask: Long, onNotifyJson: (String) -> Unit): NotificationManager? {
        val app = appRef.get() ?: return null
        return app.watchNotifications(mask, object : NotificationCallback {
            override fun onNotify(data: ByteArray?) {
                if (data != null && data.isNotEmpty()) {
                    onNotifyJson(String(data, Charsets.UTF_8))
                }
            }
        })
    }

    fun applyNativeRoutePolicy(policy: RoutePolicy): Boolean {
        return runCatching {
            Libtailscale.setRoutePolicy(policy.name)
            true
        }.getOrDefault(false)
    }

    private class ByteArrayLibInputStream(bytes: ByteArray) : InputStream {
        private val stream = ByteArrayInputStream(bytes)
        private val buffer = ByteArray(8192)

        override fun read(): ByteArray? {
            val n = stream.read(buffer)
            if (n <= 0) return null
            return buffer.copyOf(n)
        }

        override fun close() {
            stream.close()
        }
    }
}
