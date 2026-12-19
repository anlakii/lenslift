package app.lenslift

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.lenslift.core.JobState
import app.lenslift.core.humanBytes
import app.lenslift.core.humanDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/** Keeps the process alive while originals are being saved, with a progress notification. */
class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var started = false
    private var since = 0L
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground(build("Preparing transfers…", 0, 0, true))
        if (!started) {
            started = true
            since = System.currentTimeMillis()
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lenslift:transfers")
                .apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
            observe()
        }
        return START_NOT_STICKY
    }

    private fun startInForeground(n: Notification) {
        ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observe() {
        val engine = lenslift.engine
        scope.launch {
            combine(engine.jobs.jobs, engine.camera.state) { jobs, cam -> jobs to cam }
                .sample(500)
                .collect { (jobs, cam) ->
                    val active = jobs.filter { it.active }
                    if (active.isEmpty()) {
                        val batch = jobs.filter { it.finished >= since }
                        val done = batch.count { it.state == JobState.DONE }
                        val failed = batch.count { it.state == JobState.FAILED }
                        finish(done, failed)
                        return@collect
                    }
                    val total = active.sumOf { it.total }
                    val bytes = active.sumOf { it.bytes }
                    val speed = active.firstOrNull { it.state == JobState.RUNNING }?.speed ?: 0.0
                    val text = buildString {
                        append("${humanBytes(bytes)} of ${humanBytes(total)}")
                        if (!cam.online) append(" · waiting for the camera")
                        else if (speed > 0) append(" · ${humanBytes(speed.toLong())}/s · ${humanDuration((total - bytes) / speed)} left")
                    }
                    val title = "Saving ${active.size} original${if (active.size == 1) "" else "s"}"
                    notify(build(title, bytes, total, !cam.online || total <= 0, text))
                }
        }
    }

    private fun notify(n: Notification) {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) return
        try {
            NotificationManagerCompat.from(this).notify(ID, n)
        } catch (_: SecurityException) {
        }
    }

    private fun finish(done: Int, failed: Int) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (done > 0 || failed > 0) {
            val text = buildString {
                if (done > 0) append("$done saved to Pictures/${MediaStoreStore.FOLDER}")
                if (failed > 0) append(if (done > 0) ", $failed failed" else "$failed failed")
            }
            notify(
                NotificationCompat.Builder(this, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_transfer)
                    .setContentTitle("Transfers finished")
                    .setContentText(text)
                    .setContentIntent(openApp())
                    .setAutoCancel(true)
                    .build(),
            )
        }
        stopSelf()
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(title: String, bytes: Long, total: Long, indeterminate: Boolean, text: String = ""): Notification {
        val max = 1000
        val progress = if (total > 0) ((bytes.toDouble() / total) * max).toInt().coerceIn(0, max) else 0
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_transfer)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(max, progress, indeterminate)
            .setContentIntent(openApp())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** Android 15 limits data-sync services; stop cleanly when the time is up. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        lenslift.engine.log.log("Android stopped background transfers after their time limit; open Lenslift to continue")
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "transfers"
        const val ID = 1
    }
}
