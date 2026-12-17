package com.tailkite.app

import android.app.Application
import com.tailkite.app.core.api.TailscaleApiClient
import com.tailkite.app.core.engine.HybridTailscaleEngine
import com.tailkite.app.core.engine.TailscaleEngine
import com.tailkite.app.core.network.NetworkProbe
import com.tailkite.app.core.storage.AccountRepository
import com.tailkite.app.core.storage.SettingsRepository

class TailkiteApp : Application() {
    lateinit var accountRepository: AccountRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var engine: TailscaleEngine
        private set

    override fun onCreate() {
        super.onCreate()
        accountRepository = AccountRepository.createEncrypted(this)
        settingsRepository = SettingsRepository.create(this)
        engine = HybridTailscaleEngine(
            context = this,
            apiClient = TailscaleApiClient(),
            networkProbe = NetworkProbe(this)
        )
    }
}
