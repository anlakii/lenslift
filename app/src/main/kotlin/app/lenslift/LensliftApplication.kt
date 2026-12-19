package app.lenslift

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import app.lenslift.core.Engine
import app.lenslift.core.Settings
import app.lenslift.core.Sort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

/** Preferences kept between runs. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("lenslift", Context.MODE_PRIVATE)

    var host: String
        get() = sp.getString("host", "") ?: ""
        set(v) = sp.edit().putString("host", v).apply()
    var allowResized: Boolean
        get() = sp.getBoolean("allowResized", false)
        set(v) = sp.edit().putBoolean("allowResized", v).apply()
    var verbose: Boolean
        get() = sp.getBoolean("verbose", false)
        set(v) = sp.edit().putBoolean("verbose", v).apply()
    var ssid: String
        get() = sp.getString("ssid", "") ?: ""
        set(v) = sp.edit().putString("ssid", v).apply()
    var password: String
        get() = sp.getString("password", "") ?: ""
        set(v) = sp.edit().putString("password", v).apply()
    var sort: Sort
        get() = runCatching { Sort.valueOf(sp.getString("sort", "") ?: "") }.getOrDefault(Sort.NEWEST)
        set(v) = sp.edit().putString("sort", v.name).apply()
    var tileSize: Int
        get() = sp.getInt("tileSize", 112)
        set(v) = sp.edit().putInt("tileSize", v).apply()

    fun settings() = Settings(host = host.trim(), allowResized = allowResized)
}

class LensliftApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var prefs: Prefs
        private set
    lateinit var network: CameraNetwork
        private set
    lateinit var engine: Engine
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        network = CameraNetwork(this) { if (::engine.isInitialized) engine.camera.checkNow() }
        engine = Engine(
            metaDir = File(filesDir, "library"),
            store = MediaStoreStore(this),
            transport = { network },
            scope = scope,
            settings = prefs.settings(),
            echo = { Log.i("Lenslift", it) },
        )
        engine.log.verbose = prefs.verbose
        engine.open()

        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(TransferService.CHANNEL, getString(R.string.channel_transfers), NotificationManager.IMPORTANCE_LOW),
        )

        val foreground = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
            .map { it.isAtLeast(Lifecycle.State.STARTED) }
        val transferring = engine.jobs.jobs.map { list -> list.any { it.active } }.distinctUntilChanged()

        // Look for the camera while the app is visible or transfers are pending.
        scope.launch {
            combine(foreground, transferring) { fg, busy -> fg || busy }.distinctUntilChanged().collect { engine.setActive(it) }
        }
        // A foreground service keeps transfers going with the screen off.
        scope.launch {
            combine(foreground, transferring) { fg, busy -> fg to busy }.collect { (fg, busy) ->
                if (busy && fg) startTransferService()
            }
        }
        scope.launch {
            foreground.distinctUntilChanged().collect { fg ->
                if (fg) engine.catalog.refreshLocal() else engine.catalog.save()
            }
        }
    }

    private fun startTransferService() {
        runCatching { ContextCompat.startForegroundService(this, Intent(this, TransferService::class.java)) }
    }

    fun applySettings() {
        engine.settings = prefs.settings()
        engine.log.verbose = prefs.verbose
    }
}

val Context.lenslift: LensliftApplication get() = applicationContext as LensliftApplication
