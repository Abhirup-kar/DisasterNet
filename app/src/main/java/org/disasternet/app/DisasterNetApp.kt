package org.disasternet.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.disasternet.app.data.local.DisasterNetDatabase
import org.disasternet.app.data.local.MeshPersistenceStore
import org.disasternet.app.data.preferences.UserSettingsStore
import org.disasternet.app.domain.model.SystemClock
import org.disasternet.app.gateway.GatewaySyncClient
import org.disasternet.app.location.ConsentLocationProvider
import org.disasternet.app.mesh.MeshEngine
import org.disasternet.app.security.AndroidKeystoreIdentityStore
import org.disasternet.app.security.IdentityManager
import org.disasternet.app.transport.NearbyTransport

class AppContainer(application: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settingsStore = UserSettingsStore(application)
    val database = DisasterNetDatabase.getInstance(application)
    val persistence = MeshPersistenceStore(database)
    val identityStore = AndroidKeystoreIdentityStore(application)
    val identityManager = IdentityManager(identityStore)
    val transport = NearbyTransport(application, SystemClock)
    val locationProvider = ConsentLocationProvider(application, SystemClock)
    val meshEngine = MeshEngine(
        identity = identityManager,
        persistence = persistence,
        transport = transport,
        aliasProvider = { settingsStore.settings.value.alias },
        isRelayEnabled = { settingsStore.settings.value.relayEnabled },
        scope = appScope,
        clock = SystemClock
    )
    val gatewaySyncClient = GatewaySyncClient(
        settingsStore = settingsStore,
        persistence = persistence,
        meshEngine = meshEngine,
        clock = SystemClock
    )

    init {
        meshEngine.start()
    }
}

class DisasterNetApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
