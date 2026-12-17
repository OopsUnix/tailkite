package com.tailkite.app.core.api

import com.tailkite.app.model.AccountProfile
import com.tailkite.app.model.AuthType
import com.tailkite.app.model.TailscaleDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Tailscale 官方控制面 REST API v2 客户端。
 * 支持 API Access Token 与 OAuth Client 自动换取 Bearer Token。
 */
class TailscaleApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private data class CachedToken(val token: String, val expiresAtMillis: Long)

    private val oauthTokenCache = ConcurrentHashMap<String, CachedToken>()

    suspend fun fetchDevices(account: AccountProfile): Result<List<TailscaleDevice>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bearer = resolveBearerToken(account)
                val tailnet = account.tailnet.ifBlank { "-" }
                val request = Request.Builder()
                    .url("$BASE_URL/api/v2/tailnet/$tailnet/devices?fields=all")
                    .header("Authorization", "Bearer $bearer")
                    .header("Accept", "application/json")
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("Tailscale API 请求失败 (${response.code}): $body")
                    }
                    parseDevicesJson(body, json)
                }
            }
        }

    suspend fun authorizeDevice(
        account: AccountProfile,
        deviceId: String,
        authorized: Boolean = true
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bearer = resolveBearerToken(account)
            val payload = """{"authorized":$authorized}"""
            val request = Request.Builder()
                .url("$BASE_URL/api/v2/device/$deviceId/authorized")
                .header("Authorization", "Bearer $bearer")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("设备审批失败 (${response.code}): ${response.body?.string().orEmpty()}")
                }
            }
        }
    }

    suspend fun deleteDevice(account: AccountProfile, deviceId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bearer = resolveBearerToken(account)
                val request = Request.Builder()
                    .url("$BASE_URL/api/v2/device/$deviceId")
                    .header("Authorization", "Bearer $bearer")
                    .delete()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("移除设备失败 (${response.code}): ${response.body?.string().orEmpty()}")
                    }
                }
            }
        }

    private fun resolveBearerToken(account: AccountProfile): String {
        return when (account.authType) {
            AuthType.API_KEY -> {
                account.apiKey.trim().ifBlank {
                    throw IllegalStateException("未配置 API Access Token")
                }
            }
            AuthType.OAUTH_CLIENT -> {
                val now = System.currentTimeMillis()
                val cached = oauthTokenCache[account.id]
                if (cached != null && cached.expiresAtMillis - 60_000 > now) {
                    return cached.token
                }
                val form = FormBody.Builder()
                    .add("client_id", account.oauthClientId.trim())
                    .add("client_secret", account.oauthClientSecret.trim())
                    .build()
                val request = Request.Builder()
                    .url("$BASE_URL/api/v2/oauth/token")
                    .post(form)
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException("OAuth Token 换取失败 (${response.code}): $body")
                    }
                    val tokenRes = json.decodeFromString<OAuthTokenResponse>(body)
                    val expiresAt = now + tokenRes.expiresIn * 1000L
                    oauthTokenCache[account.id] = CachedToken(tokenRes.accessToken, expiresAt)
                    tokenRes.accessToken
                }
            }
        }
    }

    companion object {
        private const val BASE_URL = "https://api.tailscale.com"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun parseDevicesJson(rawJson: String, json: Json = Json { ignoreUnknownKeys = true }): List<TailscaleDevice> {
            val response = json.decodeFromString<DevicesListResponse>(rawJson)
            return response.devices.map { dto ->
                val ipv4 = dto.addresses.firstOrNull { !it.contains(":") }.orEmpty()
                val ipv6 = dto.addresses.firstOrNull { it.contains(":") }.orEmpty()
                val displayName = dto.name.substringBefore(".").ifBlank { dto.hostname.ifBlank { dto.id } }
                val online = isRecentlySeen(dto.lastSeen, dto.connectedToControl)
                val advertised = dto.advertisedRoutes.orEmpty()
                val enabled = dto.enabledRoutes.orEmpty()
                val exitFlag = dto.isExitNode ||
                    advertised.any { it == "0.0.0.0/0" || it == "::/0" } ||
                    enabled.any { it == "0.0.0.0/0" || it == "::/0" }

                TailscaleDevice(
                    id = dto.id,
                    name = displayName,
                    hostname = dto.hostname.ifBlank { displayName },
                    os = dto.os.ifBlank { "unknown" },
                    lanIp = extractLanIp(dto.endpoints) ?: "--",
                    tailscaleIp = ipv4.ifBlank { "--" },
                    ipv6 = ipv6,
                    isOnline = online,
                    lastSeenText = formatLastSeen(dto.lastSeen, online),
                    authorized = dto.authorized,
                    advertisedRoutes = advertised,
                    enabledRoutes = enabled,
                    isExitNode = dto.isExitNode,
                    isExitNodeOption = exitFlag,
                    user = dto.user,
                    clientVersion = dto.clientVersion
                )
            }
        }

        private fun extractLanIp(endpoints: List<String>?): String? {
            if (endpoints.isNullOrEmpty()) return null
            val privateEndpoint = endpoints.firstOrNull { ep ->
                ep.startsWith("192.168.") || ep.startsWith("10.") || ep.startsWith("172.")
            } ?: return null
            return privateEndpoint.substringBeforeLast(":")
        }

        private fun isRecentlySeen(lastSeenIso: String?, connectedToControl: Boolean?): Boolean {
            if (connectedToControl == true) return true
            if (lastSeenIso.isNullOrBlank()) return false
            return runCatching {
                val seen = Instant.parse(lastSeenIso)
                Duration.between(seen, Instant.now()).toMinutes() <= 5
            }.getOrDefault(false)
        }

        private fun formatLastSeen(lastSeenIso: String?, isOnline: Boolean): String {
            if (isOnline) return "当前在线"
            if (lastSeenIso.isNullOrBlank()) return "离线"
            return runCatching {
                val minutes = Duration.between(Instant.parse(lastSeenIso), Instant.now()).toMinutes()
                when {
                    minutes < 1 -> "刚刚活跃"
                    minutes < 60 -> "${minutes} 分钟前"
                    minutes < 1440 -> "${minutes / 60} 小时前"
                    else -> "${minutes / 1440} 天前"
                }
            }.getOrDefault("离线")
        }
    }
}

@Serializable
private data class OAuthTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresIn: Long = 3600
)

@Serializable
private data class DevicesListResponse(
    val devices: List<DeviceDto> = emptyList()
)

@Serializable
private data class DeviceDto(
    val id: String = "",
    val name: String = "",
    val hostname: String = "",
    val os: String = "",
    val user: String = "",
    val addresses: List<String> = emptyList(),
    val endpoints: List<String>? = null,
    val authorized: Boolean = true,
    val lastSeen: String? = null,
    val connectedToControl: Boolean? = null,
    val clientVersion: String = "",
    val advertisedRoutes: List<String>? = null,
    val enabledRoutes: List<String>? = null,
    val isExitNode: Boolean = false
)
