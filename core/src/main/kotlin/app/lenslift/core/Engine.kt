package app.lenslift.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/**
 * Everything behind the app's screens: the catalog, the camera connection
 * and the transfer queue, wired to a [Transport] and a [LocalStore].
 */
class Engine(
    metaDir: File,
    val store: LocalStore,
    transport: () -> Transport,
    val scope: CoroutineScope,
    @Volatile var settings: Settings = Settings(),
    echo: (String) -> Unit = {},
) {
    val log = AppLog(echo)
    val http = Http(transport)
    val catalog = Catalog(metaDir, store, scope, log::log)
    val camera = Camera(http, catalog, store, { settings }, log)
    val jobs = JobQueue(http, catalog, camera, store, { settings }, log)

    private var cameraLoop: Job? = null

    fun open() {
        catalog.open()
        scope.launch { jobs.worker() }
    }

    /** Starts or stops looking for the camera (e.g. while the app is in the background). */
    @Synchronized
    fun setActive(active: Boolean) {
        if (active && cameraLoop?.isActive != true) {
            cameraLoop = scope.launch { camera.run() }
        } else if (!active) {
            cameraLoop?.cancel()
            cameraLoop = null
        }
    }
}
