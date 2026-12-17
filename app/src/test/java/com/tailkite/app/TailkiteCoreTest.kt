package com.tailkite.app

import android.content.SharedPreferences
import com.tailkite.app.core.api.TailscaleApiClient
import com.tailkite.app.core.engine.HybridTailscaleEngine
import com.tailkite.app.core.engine.LocalApiClient
import com.tailkite.app.core.engine.LocalLoginProfileDto
import com.tailkite.app.core.engine.LocalUserProfileDto
import com.tailkite.app.core.engine.PeerTrafficCounters
import com.tailkite.app.core.storage.AccountRepository
import com.tailkite.app.model.AccountProfile
import com.tailkite.app.model.AuthType
import com.tailkite.app.model.TrafficSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TailkiteCoreTest {

    @Test
    fun peerTrafficUsesElapsedTimeAndResetsForDifferentPeers() {
        val previous = PeerTrafficCounters("peer-a", 1000L, 5000L, 8000L)
        val current = PeerTrafficCounters("peer-a", 3500L, 6000L, 8500L)
        assertEquals(TrafficSample(3500L, 400L, 200L), current.sampleSince(previous))
        assertEquals(TrafficSample(3500L, 0L, 0L), current.copy(peerKey = "peer-b").sampleSince(previous))
        assertEquals(TrafficSample(3500L, 0L, 200L), current.copy(receivedBytes = 1L).sampleSince(previous))
        assertEquals(TrafficSample(3500L, 0L, 0L), current.sampleSince(current))
    }

    @Test
    fun parseDevicesJson_extractsPendingSubnetAndExitNode() {
        val sampleJson = """
            {
              "devices": [
                {
                  "id": "dev-1",
                  "name": "synology-nas.home.ts.net",
                  "hostname": "synology-nas",
                  "os": "linux",
                  "addresses": ["100.64.1.10", "fd7a:115c:a1e0::10"],
                  "endpoints": ["192.168.1.10:41641", "203.0.113.5:41641"],
                  "authorized": true,
                  "connectedToControl": true,
                  "advertisedRoutes": ["192.168.1.0/24", "0.0.0.0/0"],
                  "enabledRoutes": ["192.168.1.0/24", "0.0.0.0/0"],
                  "isExitNode": true
                },
                {
                  "id": "dev-2",
                  "name": "new-ipad.home.ts.net",
                  "hostname": "new-ipad",
                  "os": "iOS",
                  "addresses": ["100.64.1.25"],
                  "authorized": false,
                  "connectedToControl": false
                }
              ]
            }
        """.trimIndent()

        val devices = TailscaleApiClient.parseDevicesJson(sampleJson)
        assertEquals(2, devices.size)

        val nas = devices[0]
        assertEquals("synology-nas", nas.name)
        assertEquals("100.64.1.10", nas.tailscaleIp)
        assertEquals("192.168.1.10", nas.lanIp)
        assertTrue(nas.isOnline)
        assertTrue(nas.authorized)
        assertTrue(nas.hasExitNodeBadge)
        assertEquals(listOf("192.168.1.0/24"), nas.subnetRoutes)

        val pending = devices[1]
        assertFalse(pending.authorized)
        assertFalse(pending.isOnline)
    }

    @Test
    fun calculateMetricsStats_computesLatencyJitterAndLoss() {
        val (avg, jitter, loss) = HybridTailscaleEngine.calculateMetricsStats(
            samplesMs = listOf(20.0, 24.0, 22.0, 26.0),
            totalSent = 5
        )
        assertEquals(23.0, avg, 0.001)
        assertEquals(3.333, jitter, 0.01)
        assertEquals(20.0, loss, 0.001)
    }

    @Test
    fun accountRepository_persistsAndSwitchesMultipleAccounts() {
        val prefs = InMemorySharedPreferences()
        val repo1 = AccountRepository(prefs)
        assertTrue(repo1.accounts.value.isEmpty())

        val first = repo1.upsertAccount(
            AccountProfile(
                id = "acct-1",
                displayName = "生产环境",
                email = "ops@prod.ts.net",
                tailnet = "prod.ts.net",
                authType = AuthType.API_KEY,
                apiKey = "tskey-api-secret"
            ),
            activate = true
        )
        repo1.upsertAccount(
            AccountProfile(
                id = "acct-2",
                displayName = "个人网",
                email = "me@home.ts.net",
                tailnet = "home.ts.net",
                authType = AuthType.OAUTH_CLIENT,
                oauthClientId = "cid",
                oauthClientSecret = "csec"
            ),
            activate = false
        )
        assertEquals("acct-1", repo1.activeAccountId.value)
        assertTrue(first.hasControlPlaneCredentials)

        // 重新构造仓库验证持久化恢复
        val repo2 = AccountRepository(prefs)
        assertEquals("acct-1", repo2.activeAccountId.value)
        assertTrue(repo2.accounts.value.any { it.id == "acct-1" && it.apiKey == "tskey-api-secret" })

        repo2.switchAccount("acct-2")
        assertEquals("acct-2", repo2.activeAccountId.value)
    }

    @Test
    fun mergeNativeProfiles_preservesExistingCachedAccounts() {
        val prefs = InMemorySharedPreferences()
        val repo = AccountRepository(prefs)
        repo.upsertAccount(
            AccountProfile(
                id = "acct-old",
                displayName = "老账号",
                email = "old@example.com",
                tailnet = "old.ts.net",
                apiKey = "secret-key"
            ),
            activate = true
        )

        repo.mergeNativeProfiles(
            nativeProfiles = listOf(
                AccountProfile(
                    id = "acct-new",
                    displayName = "新账号",
                    email = "new@example.com",
                    tailnet = "new.ts.net"
                )
            ),
            activeNativeId = "acct-new"
        )

        assertEquals(2, repo.accounts.value.size)
        assertTrue(repo.accounts.value.any { it.id == "acct-old" && it.apiKey == "secret-key" })
        assertTrue(repo.accounts.value.any { it.id == "acct-new" })
        assertEquals("acct-new", repo.activeAccountId.value)
    }

    @Test
    fun mapProfilesToAccounts_filtersUnauthenticatedEmptyProfiles() {
        val client = LocalApiClient()
        val (accounts, activeId) = client.mapProfilesToAccounts(
            profiles = listOf(
                LocalLoginProfileDto(id = "empty-temp-profile"),
                LocalLoginProfileDto(
                    id = "valid-profile",
                    name = "alice@example.com",
                    userProfile = LocalUserProfileDto(
                        loginName = "alice@example.com",
                        displayName = "Alice"
                    )
                )
            ),
            currentProfile = LocalLoginProfileDto(id = "empty-temp-profile"),
            status = null
        )

        assertEquals(1, accounts.size)
        assertEquals("valid-profile", accounts.first().id)
        assertEquals("empty-temp-profile", activeId)
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val map = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply { if (key != null) map[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply { if (key != null) map[key] = value }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply { if (key != null) map[key] = value }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply { if (key != null) map[key] = value }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply { if (key != null) map[key] = value }
            override fun remove(key: String?): SharedPreferences.Editor = apply { if (key != null) map.remove(key) }
            override fun clear(): SharedPreferences.Editor = apply { map.clear() }
            override fun commit(): Boolean = true
            override fun apply() {}
        }
    }
}
