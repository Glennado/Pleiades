package com.dormsign.app

import android.app.Application
import com.dormsign.app.core.campus.CampusSessionManager
import com.dormsign.app.core.captcha.SliderCaptchaSolver
import com.dormsign.app.core.protocol.ChaoxingClientManager
import com.dormsign.app.core.signer.SignEngine
import com.dormsign.app.data.AppStore
import com.dormsign.app.service.AutoSignCoordinator
import com.dormsign.app.service.DeadlineSyncWorker
import com.dormsign.app.service.NotificationHelper

class DormSignApp : Application() {
    lateinit var store: AppStore
        private set
    lateinit var clientManager: ChaoxingClientManager
        private set
    lateinit var captchaSolver: SliderCaptchaSolver
        private set
    lateinit var signEngine: SignEngine
        private set
    lateinit var autoSignCoordinator: AutoSignCoordinator
        private set
    lateinit var campusManager: CampusSessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        store = AppStore(this)
        clientManager = ChaoxingClientManager(this, store)
        captchaSolver = SliderCaptchaSolver(this)
        signEngine = SignEngine(this, clientManager, captchaSolver, store)
        autoSignCoordinator = AutoSignCoordinator(this, store, clientManager, signEngine)
        campusManager = CampusSessionManager(store)

        val settings = store.current.monitorSettings
        DeadlineSyncWorker.schedule(
            context = this,
            intervalHours = settings.deadlineSyncIntervalHours,
            enabled = settings.enableDeadlineSync
        )
    }
}
