package com.tailkite.app.core.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.tailkite.app.model.AccountProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * 负责多个 Tailscale 账号登录态与 API 凭证的加密持久化存储与快速切换。
 */
class AccountRepository(
    private val prefs: SharedPreferences,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) {
    private val _accounts = MutableStateFlow<List<AccountProfile>>(emptyList())
    val accounts: StateFlow<List<AccountProfile>> = _accounts.asStateFlow()

    private val _activeAccountId = MutableStateFlow<String?>(null)
    val activeAccountId: StateFlow<String?> = _activeAccountId.asStateFlow()

    init {
        loadFromStorage()
    }

    fun getActiveAccount(): AccountProfile? {
        val id = _activeAccountId.value
        return _accounts.value.firstOrNull { it.id == id } ?: _accounts.value.firstOrNull()
    }

    fun switchAccount(accountId: String): AccountProfile? {
        val target = _accounts.value.firstOrNull { it.id == accountId } ?: return null
        val updatedList = _accounts.value.map {
            if (it.id == accountId) it.copy(
                isLoggedIn = true,
                lastActiveAt = System.currentTimeMillis()
            ) else it
        }
        _accounts.value = updatedList
        _activeAccountId.value = accountId
        persist()
        return target
    }

    fun upsertAccount(profile: AccountProfile, activate: Boolean = false): AccountProfile {
        val normalized = if (profile.id.isBlank()) {
            profile.copy(id = UUID.randomUUID().toString())
        } else {
            profile
        }
        val current = _accounts.value.toMutableList()
        val index = current.indexOfFirst { it.id == normalized.id }
        if (index >= 0) {
            current[index] = normalized
        } else {
            current.add(normalized)
        }
        _accounts.value = current
        if (activate || _activeAccountId.value == null) {
            _activeAccountId.value = normalized.id
        }
        persist()
        return normalized
    }

    fun deleteAccount(accountId: String) {
        val remaining = _accounts.value.filterNot { it.id == accountId }
        _accounts.value = remaining
        if (_activeAccountId.value == accountId) {
            _activeAccountId.value = remaining.firstOrNull()?.id
        }
        persist()
    }

    fun updateCachedTailscaleIp(accountId: String, tailscaleIp: String) {
        _accounts.value = _accounts.value.map {
            if (it.id == accountId) it.copy(cachedTailscaleIp = tailscaleIp) else it
        }
        persist()
    }

    /**
     * 将 Go 内核 ProfileManager 返回的真实登录账号增量合并到本地加密缓存：
     * - 保留用户自定义的备注名与控制面 API Key / OAuth 凭证；
     * - 用内核颁发的最新 email、tailnet、cachedTailscaleIp、cachedHostname 刷新；
     * - 保留本地已持久化、但当前内核列表暂未包含的账号，避免取消登录或内核状态抖动导致缓存丢失。
     */
    fun mergeNativeProfiles(nativeProfiles: List<AccountProfile>, activeNativeId: String?) {
        if (nativeProfiles.isEmpty()) return
        val existingById = _accounts.value.associateBy { it.id }
        val updatedNative = nativeProfiles.map { native ->
            val existing = existingById[native.id]
            if (existing != null) {
                existing.copy(
                    email = native.email.ifBlank { existing.email },
                    tailnet = if (native.tailnet.isNotBlank() && native.tailnet != "-") native.tailnet else existing.tailnet,
                    tailnetDnsName = native.tailnetDnsName.ifBlank { existing.tailnetDnsName },
                    cachedTailscaleIp = native.cachedTailscaleIp.ifBlank { existing.cachedTailscaleIp },
                    cachedHostname = native.cachedHostname.ifBlank { existing.cachedHostname },
                    isLoggedIn = true
                )
            } else {
                native
            }
        }
        val nativeIds = updatedNative.map { it.id }.toSet()
        val preservedLocal = _accounts.value.filterNot { it.id in nativeIds }
        val mergedList = updatedNative + preservedLocal
        _accounts.value = mergedList
        if (!activeNativeId.isNullOrBlank() && mergedList.any { it.id == activeNativeId }) {
            _activeAccountId.value = activeNativeId
        } else if (_activeAccountId.value == null || mergedList.none { it.id == _activeAccountId.value }) {
            _activeAccountId.value = mergedList.firstOrNull()?.id
        }
        persist()
    }

    private fun loadFromStorage() {
        val raw = prefs.getString(KEY_ACCOUNTS_JSON, null)
        val parsed = if (!raw.isNullOrBlank()) {
            runCatching { json.decodeFromString<List<AccountProfile>>(raw) }.getOrNull()
        } else {
            null
        }
        val list = parsed.orEmpty().filterNot { it.id == "demo-home" || it.id == "demo-work" }
        _accounts.value = list
        val savedActive = prefs.getString(KEY_ACTIVE_ACCOUNT_ID, null)
        _activeAccountId.value = list.firstOrNull { it.id == savedActive }?.id ?: list.firstOrNull()?.id
        if (parsed != null && list.size != parsed.size) {
            persist()
        }
    }

    private fun persist() {
        prefs.edit()
            .putString(KEY_ACCOUNTS_JSON, json.encodeToString(_accounts.value))
            .putString(KEY_ACTIVE_ACCOUNT_ID, _activeAccountId.value)
            .apply()
    }

    companion object {
        private const val PREF_NAME = "tailkite_accounts_secure"
        private const val KEY_ACCOUNTS_JSON = "accounts_json"
        private const val KEY_ACTIVE_ACCOUNT_ID = "active_account_id"

        fun createEncrypted(context: Context): AccountRepository {
            val prefs = runCatching {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context,
                    PREF_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            }.getOrElse {
                context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            }
            return AccountRepository(prefs)
        }
    }
}
