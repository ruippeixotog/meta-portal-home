package net.ruippeixotog.metaportalhome

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.ruippeixotog.metaportalhome.core.sight.Approach
import net.ruippeixotog.metaportalhome.core.sight.Lens
import net.ruippeixotog.metaportalhome.core.sight.Sighting

/** Whether the dashboard can tell where people are, or what it is missing. */
enum class Eyes {
    STARTING,
    /** The device has no people detection of its own. */
    UNSUPPORTED,
    /** Reading the system log has to be allowed over adb. */
    NOT_ALLOWED,
    /** It was allowed, which counts from the next start of the app. */
    NEEDS_RESTART,
    /** The camera is off, as when its cover is closed. */
    NO_CAMERA,
    /** The camera is on, but the Portal does not log what it sees. */
    NO_RECORDS,
    READY,
}

/**
 * Follows how near people are. The Portal's own software finds them with its camera, and writes
 * where they are to the system log when its "Enable AI logging" is on.
 */
class Sight(private val context: Context) {
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val lens by lazy { Lens(angle() ?: USUAL_ANGLE) }
    /** The cameras in use, by any app. */
    private val busy = mutableSetOf<String>()
    private val watcher =
        object : CameraManager.AvailabilityCallback() {
            override fun onCameraAvailable(id: String) {
                busy -= id
            }

            override fun onCameraUnavailable(id: String) {
                busy += id
            }
        }

    val eyes = MutableStateFlow(Eyes.STARTING)
    /** Metres to the nearest person, or null when nobody is in sight. */
    val distance = MutableStateFlow<Double?>(null)
    val near = MutableStateFlow(false)

    /** Follows people until it is cancelled. Those within [reach] metres are near. */
    suspend fun run(reach: StateFlow<Float>) {
        cameras.registerAvailabilityCallback(context.mainExecutor, watcher)
        try {
            while (true) {
                val missing = missing()
                eyes.value = missing ?: Eyes.STARTING
                if (missing == null)
                    try {
                        follow(reach)
                    } catch (_: IOException) {
                        forget()
                    }
                delay(RETRY)
            }
        } finally {
            cameras.unregisterAvailabilityCallback(watcher)
            forget()
        }
    }

    /** Fails when the log can no longer be read. */
    private suspend fun follow(reach: StateFlow<Float>): Unit = coroutineScope {
        val sightings = sightings().produceIn(this)
        var approach = Approach()
        while (true) {
            val sighting = withTimeoutOrNull(PATIENCE) { sightings.receive() }
            if (sighting == null) {
                forget()
                approach = Approach()
                eyes.value = if (busy.isEmpty()) Eyes.NO_CAMERA else Eyes.NO_RECORDS
            } else {
                distance.value = lens.nearest(sighting)
                near.value = approach.see(distance.value, reach.value.toDouble())
                eyes.value = Eyes.READY
            }
        }
    }

    /** Opens the screen of the Portal's software that has "Enable AI logging". */
    fun openLogging() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .setComponent(ComponentName(DETECTOR, "com.facebook.alohaapp.app.MainActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** Starts the app again, in a new process. */
    fun restart() {
        context.startActivity(
            Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)),
        )
        Runtime.getRuntime().exit(0)
    }

    private fun forget() {
        distance.value = null
        near.value = false
    }

    private fun missing(): Eyes? =
        when {
            runCatching { context.packageManager.getPackageInfo(DETECTOR, 0) }.isFailure ->
                Eyes.UNSUPPORTED
            context.checkSelfPermission(Manifest.permission.READ_LOGS) !=
                PackageManager.PERMISSION_GRANTED -> Eyes.NOT_ALLOWED
            !readsLogs() -> Eyes.NEEDS_RESTART
            else -> null
        }

    /**
     * Whether this process belongs to Android's group of log readers, which is set as it starts.
     */
    private fun readsLogs() =
        File("/proc/self/status").useLines { lines ->
            lines
                .firstOrNull { it.startsWith("Groups:") }
                .orEmpty()
                .split(' ', '\t')
                .contains("$LOG_GROUP")
        }

    /** Each new sighting. It fails when the log can no longer be read. */
    private fun sightings(): Flow<Sighting> = callbackFlow {
        val log =
            ProcessBuilder(
                    listOf("logcat", "-v", "raw", "-T", "1", "-e", Sighting.RECORD) +
                        listOf("-s", "aloha.AiMetricsLocalLogger:I"),
                )
                .redirectErrorStream(true)
                .start()
        launch {
            // Reading fails when the process is stopped below.
            runCatching {
                log.inputStream.bufferedReader().useLines { lines ->
                    lines
                        .mapNotNull(Sighting::parse)
                        // The log starts with its last record, which can be old.
                        .filter { System.currentTimeMillis() - it.at < PATIENCE }
                        .forEach { trySend(it) }
                }
            }
            close(IOException("The log ended"))
        }
        awaitClose { log.destroy() }
    }
        .flowOn(Dispatchers.IO)

    /** The angle that the Portal's camera says it sees from side to side, or null without one. */
    private fun angle(): Double? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val key =
                CameraCharacteristics.Key(
                    "com.facebook.alohasdk.static.hor_view_angle",
                    Float::class.javaObjectType,
                )
            cameras.cameraIdList.firstNotNullOfOrNull {
                cameras.getCameraCharacteristics(it)[key]
            }
        }
            .getOrNull()
            ?.toDouble()
    }

    private companion object {
        const val DETECTOR = "com.facebook.portal.aiservice"
        /** Android's `log` group. */
        const val LOG_GROUP = 1007
        /** Degrees from side to side, for a Portal that doesn't say. It is a 10-inch Portal's. */
        const val USUAL_ANGLE = 99.5
        /** How long to wait before looking again for what is missing, in milliseconds. */
        const val RETRY = 2_000L
        /** How long to go without a sighting before something is wrong, in milliseconds. */
        const val PATIENCE = 5_000L
    }
}
