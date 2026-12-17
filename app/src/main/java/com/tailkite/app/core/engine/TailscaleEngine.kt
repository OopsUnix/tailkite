package com.tailkite.app.core.engine

import com.tailkite.app.model.AccountProfile
import com.tailkite.app.model.LinkMetrics
import com.tailkite.app.model.LocalNetworkInfo
import com.tailkite.app.model.RoutePolicy
import com.tailkite.app.model.TailscaleDevice
import com.tailkite.app.model.TrafficSample
import com.tailkite.app.model.VpnState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Tailscale 核心引擎抽象接口。
 */
interface TailscaleEngine {
    val vpnState: StateFlow<VpnState>
    val localNetworkInfo: StateFlow<LocalNetworkInfo>
    val devices: StateFlow<List<TailscaleDevice>>
    val linkMetrics: StateFlow<LinkMetrics>
    val trafficHistory: StateFlow<List<TrafficSample>>
    val lastError: StateFlow<String?>
    val authUrlEvents: SharedFlow<String>
    val loginCompletedEvents: SharedFlow<Unit>

    suspend fun startVpn(account: AccountProfile?, policy: RoutePolicy)
    suspend fun stopVpn()
    suspend fun triggerInteractiveLogin()
    suspend fun cancelInteractiveLogin()
    suspend fun fetchNativeProfiles(): Pair<List<AccountProfile>, String?>
    suspend fun switchNativeProfile(profileId: String): Result<Unit>
    suspend fun deleteNativeProfile(profileId: String): Result<Unit>
    suspend fun setRoutePolicy(policy: RoutePolicy, account: AccountProfile?)
    suspend fun selectMonitorTarget(deviceId: String)
    suspend fun refreshNetworkInfo(account: AccountProfile?)
    suspend fun refreshDevices(account: AccountProfile?)
    suspend fun approveDevice(account: AccountProfile, deviceId: String): Result<Unit>
    suspend fun rejectDevice(account: AccountProfile, deviceId: String): Result<Unit>
    fun clearError()
}
