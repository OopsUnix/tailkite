package com.tailkite.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tailkite.app.TailkiteApp
import com.tailkite.app.model.AccountProfile
import com.tailkite.app.model.AppLanguage
import com.tailkite.app.model.LinkMetrics
import com.tailkite.app.model.LocalNetworkInfo
import com.tailkite.app.model.RoutePolicy
import com.tailkite.app.model.TailscaleDevice
import com.tailkite.app.model.ThemeMode
import com.tailkite.app.model.TrafficSample
import com.tailkite.app.model.VpnState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TailkiteUiState(
    val vpnState: VpnState = VpnState.DISCONNECTED,
    val localNetworkInfo: LocalNetworkInfo = LocalNetworkInfo(),
    val devices: List<TailscaleDevice> = emptyList(),
    val pendingDevices: List<TailscaleDevice> = emptyList(),
    val authorizedDevices: List<TailscaleDevice> = emptyList(),
    val linkMetrics: LinkMetrics = LinkMetrics(),
    val trafficHistory: List<TrafficSample> = emptyList(),
    val routePolicy: RoutePolicy = RoutePolicy.DIRECT_FIRST,
    val accounts: List<AccountProfile> = emptyList(),
    val activeAccount: AccountProfile? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TailkiteApp
    private val accountRepo = app.accountRepository
    private val settingsRepo = app.settingsRepository
    private val engine = app.engine

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    val authUrlEvents: SharedFlow<String> = engine.authUrlEvents
    val loginCompletedEvents: SharedFlow<Unit> = engine.loginCompletedEvents

    private val coreFlow = combine(
        engine.vpnState,
        engine.localNetworkInfo,
        engine.devices,
        engine.linkMetrics,
        engine.trafficHistory
    ) { vpnState, localInfo, devices, metrics, history ->
        CoreSnapshot(vpnState, localInfo, devices, metrics, history)
    }

    private val configFlow = combine(
        accountRepo.accounts,
        accountRepo.activeAccountId,
        settingsRepo.routePolicy,
        settingsRepo.themeMode,
        settingsRepo.appLanguage
    ) { accounts, activeId, policy, theme, language ->
        ConfigSnapshot(accounts, activeId, policy, theme, language)
    }

    val uiState: StateFlow<TailkiteUiState> = combine(
        coreFlow,
        configFlow,
        _isRefreshing,
        engine.lastError
    ) { core, config, refreshing, error ->
        val activeAccount = config.accounts.firstOrNull { it.id == config.activeId }
            ?: config.accounts.firstOrNull()
        TailkiteUiState(
            vpnState = core.vpnState,
            localNetworkInfo = core.localInfo,
            devices = core.devices,
            pendingDevices = core.devices.filter { !it.authorized },
            authorizedDevices = core.devices.filter { it.authorized },
            linkMetrics = core.metrics,
            trafficHistory = core.history,
            routePolicy = config.policy,
            accounts = config.accounts,
            activeAccount = activeAccount,
            themeMode = config.theme,
            appLanguage = config.language,
            isRefreshing = refreshing,
            errorMessage = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TailkiteUiState()
    )

    init {
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            _isRefreshing.value = true
            val (nativeProfiles, activeNativeId) = engine.fetchNativeProfiles()
            accountRepo.mergeNativeProfiles(nativeProfiles, activeNativeId)
            val account = accountRepo.getActiveAccount()
            engine.refreshNetworkInfo(account)
            engine.refreshDevices(account)
            settingsRepo.selectedTargetId.value?.let { savedTarget ->
                engine.selectMonitorTarget(savedTarget)
            }
            _isRefreshing.value = false
        }
    }

    fun onLoginCompleted() {
        viewModelScope.launch {
            refreshAll()
            _toastEvents.tryEmit("Tailscale 账号登录成功")
        }
    }

    fun onLoginCancelled() {
        viewModelScope.launch {
            engine.cancelInteractiveLogin()
            refreshAll()
        }
    }

    fun startVpnConfirmed() {
        viewModelScope.launch {
            val account = accountRepo.getActiveAccount()
            engine.startVpn(account, settingsRepo.routePolicy.value)
            _toastEvents.tryEmit("正在启动 Tailscale VPN")
        }
    }

    fun stopVpn() {
        viewModelScope.launch {
            engine.stopVpn()
            _toastEvents.tryEmit("已断开 Tailscale VPN")
        }
    }

    fun triggerBrowserLogin() {
        viewModelScope.launch {
            engine.triggerInteractiveLogin()
            _toastEvents.tryEmit("正在打开登录页面...")
        }
    }

    fun setRoutePolicy(policy: RoutePolicy) {
        viewModelScope.launch {
            settingsRepo.setRoutePolicy(policy)
            engine.setRoutePolicy(policy, accountRepo.getActiveAccount())
            _toastEvents.tryEmit("已切换为${policy.label}")
        }
    }

    fun selectMonitorTarget(device: TailscaleDevice) {
        viewModelScope.launch {
            settingsRepo.setSelectedTargetId(device.id)
            engine.selectMonitorTarget(device.id)
            _toastEvents.tryEmit("已切换监控目标：${device.name}")
        }
    }

    fun approveDevice(device: TailscaleDevice) {
        viewModelScope.launch {
            val account = accountRepo.getActiveAccount() ?: return@launch
            val result = engine.approveDevice(account, device.id)
            if (result.isSuccess) {
                _toastEvents.tryEmit("已批准 ${device.name} 接入组网")
            } else {
                _toastEvents.tryEmit(result.exceptionOrNull()?.message ?: "审批失败")
            }
        }
    }

    fun rejectDevice(device: TailscaleDevice) {
        viewModelScope.launch {
            val account = accountRepo.getActiveAccount() ?: return@launch
            val result = engine.rejectDevice(account, device.id)
            if (result.isSuccess) {
                _toastEvents.tryEmit("已拒绝 ${device.name} 接入")
            } else {
                _toastEvents.tryEmit(result.exceptionOrNull()?.message ?: "操作失败")
            }
        }
    }

    fun switchAccount(accountId: String) {
        viewModelScope.launch {
            engine.switchNativeProfile(accountId)
            val switched = accountRepo.switchAccount(accountId) ?: return@launch
            engine.refreshNetworkInfo(switched)
            engine.refreshDevices(switched)
            if (engine.vpnState.value == VpnState.CONNECTED) {
                engine.startVpn(switched, settingsRepo.routePolicy.value)
            }
            _toastEvents.tryEmit("已切换至账号：${switched.displayName}")
        }
    }

    fun saveAccount(profile: AccountProfile, activate: Boolean) {
        viewModelScope.launch {
            val saved = accountRepo.upsertAccount(profile, activate = activate)
            if (activate || accountRepo.getActiveAccount()?.id == saved.id) {
                engine.refreshNetworkInfo(saved)
                engine.refreshDevices(saved)
            }
            _toastEvents.tryEmit("已保存账号：${saved.displayName}")
        }
    }

    fun deleteAccount(accountId: String) {
        viewModelScope.launch {
            engine.deleteNativeProfile(accountId)
            accountRepo.deleteAccount(accountId)
            refreshAll()
            _toastEvents.tryEmit("已移除缓存账号")
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        settingsRepo.setThemeMode(mode)
    }

    fun setAppLanguage(language: AppLanguage) {
        settingsRepo.setAppLanguage(language)
        _toastEvents.tryEmit("界面语言已切换为：${language.label}")
    }

    fun clearError() {
        engine.clearError()
    }

    private data class CoreSnapshot(
        val vpnState: VpnState,
        val localInfo: LocalNetworkInfo,
        val devices: List<TailscaleDevice>,
        val metrics: LinkMetrics,
        val history: List<TrafficSample>
    )

    private data class ConfigSnapshot(
        val accounts: List<AccountProfile>,
        val activeId: String?,
        val policy: RoutePolicy,
        val theme: ThemeMode,
        val language: AppLanguage
    )
}
