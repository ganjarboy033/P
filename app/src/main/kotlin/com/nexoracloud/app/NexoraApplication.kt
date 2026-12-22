package com.nexoracloud.app

import android.app.Application
import android.content.Context
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.NexoraIndexDb
import com.nexoracloud.app.data.store.ActivityLog
import com.nexoracloud.app.data.vault.SafeRegistryStore
import com.nexoracloud.app.data.vault.VaultRepository
import com.nexoracloud.app.data.store.TrashStore
import com.nexoracloud.app.data.tdlib.TdRepository
import com.nexoracloud.app.transfer.TransferManager
import com.nexoracloud.app.util.DebugLogger

/** Penyimpan singleton aplikasi (TDLib + antrean transfer). */
object Graph {
    lateinit var appContext: Context
        private set
    lateinit var td: TdRepository
        private set
    lateinit var transfers: TransferManager
        private set
    lateinit var log: ActivityLog
        private set
    lateinit var trash: TrashStore
        private set
    lateinit var vault: VaultRepository
        private set
    lateinit var safeRegistry: SafeRegistryStore
        private set
    lateinit var indexDb: NexoraIndexDb
        private set

    fun init(app: Application) {
        if (::td.isInitialized) return
        appContext = app.applicationContext
        DebugLogger.init(appContext)
        FeatureSwitches.syncFrom(SettingsStore(appContext))
        indexDb = NexoraIndexDb(app)
        log = ActivityLog(app)
        trash = TrashStore(app)
        vault = VaultRepository(app)
        safeRegistry = SafeRegistryStore(app)
        td = TdRepository(app)
        transfers = TransferManager(app, td, log)
        DebugLogger.system("INFO", "Nexora Cloud Graph diinisialisasi")
    }
}

class NexoraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }
}
