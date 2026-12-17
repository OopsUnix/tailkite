package com.tailkite.app.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.tailkite.app.model.LocalNetworkInfo
import com.tailkite.app.model.NatType
import com.tailkite.app.model.NetworkType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * 探测本机网络类型（Wi-Fi / 移动数据）、局域网 IP、公网 IPv4 / IPv6 与 STUN NAT 类型。
 */
class NetworkProbe(
    private val context: Context
) {
    private val ipv4Client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val all = Dns.SYSTEM.lookup(hostname)
                val v4 = all.filterIsInstance<Inet4Address>()
                return v4.ifEmpty { all }
            }
        })
        .build()

    private val ipv6Client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val all = Dns.SYSTEM.lookup(hostname)
                val v6 = all.filterIsInstance<Inet6Address>()
                return v6.ifEmpty { all }
            }
        })
        .build()

    private data class StunResult(val mappedIp: String, val mappedPort: Int)

    suspend fun probe(
        tailscaleIp: String,
        hostname: String
    ): LocalNetworkInfo = withContext(Dispatchers.IO) {
        val networkType = detectNetworkType()
        val lanIp = detectLanIpv4() ?: "--"

        // 1. 先做同源端口 STUN 探测，同时可拿到映射出的真实公网 IPv4
        val (natType, stunPublicIpv4) = probeNatAndStunIp(networkType, lanIp)

        // 2. 多源探测公网 IPv4（STUN 映射 IPv4 作为兜底）
        val publicIpv4 = fetchFirstAvailable(
            client = ipv4Client,
            urls = listOf(
                "https://4.ipw.cn",
                "https://api-ipv4.ip.sb/ip",
                "https://api4.ipify.org"
            ),
            validator = { !it.contains(":") && it.count { ch -> ch == '.' } == 3 }
        ) ?: stunPublicIpv4 ?: "未获取"

        // 3. 多源探测公网 IPv6
        val publicIpv6 = fetchFirstAvailable(
            client = ipv6Client,
            urls = listOf(
                "https://6.ipw.cn",
                "https://api6.ipify.org"
            ),
            validator = { it.contains(":") }
        ) ?: "未分配"

        val finalNatType = if (lanIp != "--" && lanIp == publicIpv4) {
            NatType.OPEN_INTERNET
        } else {
            natType
        }

        LocalNetworkInfo(
            hostname = hostname.ifBlank { Build.MODEL ?: "android-tailkite" },
            publicIpv4 = publicIpv4,
            publicIpv6 = publicIpv6,
            tailscaleIp = tailscaleIp.ifBlank { "未分配" },
            lanIp = lanIp,
            networkType = networkType,
            natType = finalNatType,
            preferredDerp = "--"
        )
    }

    fun detectNetworkType(): NetworkType {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkType.NONE
        val activeNetwork = cm.activeNetwork ?: return NetworkType.NONE
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return NetworkType.NONE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkType.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkType.ETHERNET
            else -> NetworkType.NONE
        }
    }

    private fun detectLanIpv4(): String? = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        for (ni in interfaces) {
            if (!ni.isUp || ni.isLoopback || ni.name.startsWith("tun")) continue
            for (addr in ni.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    return addr.hostAddress
                }
            }
        }
        null
    }.getOrNull()

    private fun fetchFirstAvailable(
        client: OkHttpClient,
        urls: List<String>,
        validator: (String) -> Boolean
    ): String? {
        for (url in urls) {
            val result = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "TailKite/1.0")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body?.string()?.trim()?.takeIf { it.isNotBlank() && validator(it) }
                    } else null
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    /**
     * 复用同一个本地 UDP Socket（固定同一源端口）向多个不同 STUN 服务器发送 RFC 5389 Binding Request，
     * 准确判断公网映射端口是否随目标变化（区分锥型 NAT 与对称型 NAT），并提取公网 IPv4。
     */
    private fun probeNatAndStunIp(
        networkType: NetworkType,
        lanIp: String
    ): Pair<NatType, String?> {
        if (networkType == NetworkType.NONE) return NatType.UNKNOWN to null

        val stunServers = listOf(
            "stun.miwifi.com" to 3478,
            "stun.cloudflare.com" to 3478,
            "stun.qq.com" to 3478
        )

        val results = mutableListOf<StunResult>()
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 1800
                for ((host, port) in stunServers) {
                    if (results.size >= 2) break
                    val res = queryStunOverSocket(socket, host, port)
                    if (res != null) {
                        results.add(res)
                    }
                }
            }
        }

        val publicIp = results.firstOrNull()?.mappedIp
        val natType = when {
            results.size >= 2 -> {
                val first = results[0]
                val second = results[1]
                when {
                    lanIp != "--" && first.mappedIp == lanIp -> NatType.OPEN_INTERNET
                    first.mappedIp == second.mappedIp && first.mappedPort == second.mappedPort -> NatType.FULL_CONE
                    else -> NatType.SYMMETRIC
                }
            }
            results.size == 1 -> {
                if (lanIp != "--" && results[0].mappedIp == lanIp) NatType.OPEN_INTERNET
                else NatType.PORT_RESTRICTED
            }
            else -> NatType.UNKNOWN
        }
        return natType to publicIp
    }

    private fun queryStunOverSocket(socket: DatagramSocket, host: String, port: Int): StunResult? = runCatching {
        // 强制解析 IPv4 地址以确保拿到 IPv4 映射
        val ipv4Addr = InetAddress.getAllByName(host).firstOrNull { it is Inet4Address } ?: return null
        val txId = Random.nextBytes(12)
        val request = ByteBuffer.allocate(20).apply {
            putShort(0x0001) // Binding Request
            putShort(0x0000) // Message Length
            putInt(0x2112A442) // Magic Cookie
            put(txId)
        }.array()
        socket.send(DatagramPacket(request, request.size, ipv4Addr, port))

        val buffer = ByteArray(512)
        val responsePacket = DatagramPacket(buffer, buffer.size)
        socket.receive(responsePacket)
        val len = responsePacket.length
        if (len < 20) return null

        val resp = ByteBuffer.wrap(buffer, 0, len)
        resp.position(20)
        while (resp.remaining() >= 4) {
            val attrType = resp.short.toInt() and 0xFFFF
            val attrLen = resp.short.toInt() and 0xFFFF
            if (resp.remaining() < attrLen) break
            if ((attrType == 0x0020 || attrType == 0x0001) && attrLen >= 8) {
                resp.get() // reserved
                val family = resp.get().toInt() and 0xFF
                val rawPort = resp.short.toInt() and 0xFFFF
                val rawIp = resp.int
                if (family == 0x01) { // IPv4
                    val mappedPort = if (attrType == 0x0020) rawPort xor 0x2112 else rawPort
                    val ipInt = if (attrType == 0x0020) rawIp xor 0x2112A442 else rawIp
                    val ipStr = "${(ipInt ushr 24) and 0xFF}.${(ipInt ushr 16) and 0xFF}.${(ipInt ushr 8) and 0xFF}.${ipInt and 0xFF}"
                    return StunResult(ipStr, mappedPort)
                }
            }
            val padded = (attrLen + 3) and 3.inv()
            resp.position((resp.position() + padded).coerceAtMost(len))
        }
        null
    }.getOrNull()
}
