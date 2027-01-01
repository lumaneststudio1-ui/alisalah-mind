package com.alisalah.mind.data.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Persistent-per-session foreground service (`foregroundServiceType="microphone"`) started ONCE
 * via [OrbMicBridgeActivity] when the floating orb starts listening from outside the app.
 *
 * Keeping this service alive across consecutive commands in continuous mode gives us:
 *  - Legal `PROCESS_CAPABILITY_FOREGROUND_MICROPHONE` on Android 14–16 (targetSdk 36)
 *  - Zero repeated bridge Activity flashes or focus loss between back-to-back commands!
 *  - Clean `stopForeground` + `stopSelf` the instant the session ends.
 */
class OrbMicCaptureService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var captureJob: Job? = null
    @Volatile
    private var foregroundActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instanceRef = WeakReference(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END_SESSION) {
            MindAccessibilityService.stopActiveOrbTask()
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val fgOk = startForegroundSafe(statusText = pendingNotificationStatus)
        foregroundActive = fgOk
        notifyBridgeReady()
        sessionReadyDeferred?.complete(fgOk)

        if (!fgOk) {
            stopSelfSafely()
        }
        return START_NOT_STICKY
    }

    private fun startCaptureJob(req: CaptureRequest) {
        captureJob?.cancel()
        activeRequest = req
        updateNotification(req.notifStatus)
        captureJob = serviceScope.launch {
            try {
                val res = AudioCaptureHelper.recordUtteranceWav(
                    stopSignal = req.stopSignal,
                    onAmplitude = req.onAmplitude,
                    onStatus = req.onStatus
                )
                req.result.complete(res)
            } catch (ce: CancellationException) {
                req.result.cancel(ce)
                throw ce
            } catch (e: Exception) {
                req.result.complete(Result.failure(e))
            } finally {
                if (activeRequest === req) {
                    activeRequest = null
                }
            }
        }
    }

    private fun startForegroundSafe(statusText: String): Boolean {
        val notif = buildNotification(statusText)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            Log.d("OrbMicCapture", "Started microphone foreground session")
            true
        }.getOrElse {
            Log.w("OrbMicCapture", "startForeground(microphone) failed: ${it.message}")
            false
        }
    }

    private fun updateNotification(statusText: String) {
        if (!foregroundActive) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.notify(NOTIF_ID, buildNotification(statusText)) }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val ch = NotificationChannel(
                CHANNEL_ID,
                "التقاط صوت الكرة العائمة",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            91,
            Intent(this, OrbMicCaptureService::class.java).setAction(ACTION_END_SESSION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("يزن يستمع لك الآن")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "إيقاف", stopIntent)
            .build()
    }

    private fun stopSelfSafely() {
        foregroundActive = false
        captureJob?.cancel()
        captureJob = null
        activeRequest?.let { req ->
            req.stopSignal.set(true)
            if (!req.result.isCompleted) {
                req.result.complete(Result.failure(IllegalStateException("تم إيقاف خدمة التقاط الصوت.")))
            }
            activeRequest = null
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf()
    }

    override fun onDestroy() {
        foregroundActive = false
        sessionReadyDeferred?.let { if (!it.isCompleted) it.complete(false) }
        sessionReadyDeferred = null
        activeRequest?.let { req ->
            if (!req.result.isCompleted) {
                req.result.complete(Result.failure(IllegalStateException("تم إيقاف خدمة التقاط الصوت.")))
            }
            activeRequest = null
        }
        captureJob?.cancel()
        serviceScope.cancel()
        if (instanceRef?.get() === this) instanceRef = null
        super.onDestroy()
    }

    data class CaptureRequest(
        val stopSignal: AtomicBoolean,
        val notifStatus: String,
        val onAmplitude: (Float) -> Unit,
        val onStatus: (String) -> Unit,
        val result: CompletableDeferred<Result<ByteArray>> = CompletableDeferred()
    )

    companion object {
        private const val CHANNEL_ID = "orb_mic_capture_channel"
        private const val NOTIF_ID = 4099
        private const val ACTION_END_SESSION = "com.alisalah.mind.orb_mic.END_SESSION"

        @Volatile
        private var instanceRef: WeakReference<OrbMicCaptureService>? = null

        @Volatile
        private var activeRequest: CaptureRequest? = null

        @Volatile
        private var sessionReadyDeferred: CompletableDeferred<Boolean>? = null

        @Volatile
        private var pendingNotificationStatus: String = "قل أمرك — أو «توقف» للإغلاق"

        @Volatile
        var onBridgeCanFinish: (() -> Unit)? = null

        private fun notifyBridgeReady() {
            val cb = onBridgeCanFinish
            onBridgeCanFinish = null
            cb?.invoke()
        }

        fun notifyBridgeLaunchFailed() {
            sessionReadyDeferred?.complete(false)
            notifyBridgeReady()
        }

        /**
         * Ensures a microphone foreground service session is active.
         * Returns immediately with `true` if already running (zero Activity flash on subsequent turns!).
         */
        suspend fun ensureForegroundSession(context: Context, continuous: Boolean): Boolean {
            if (instanceRef?.get()?.foregroundActive == true) return true
            pendingNotificationStatus = if (continuous) {
                "استماع متواصل — قل «توقف» أو اضغط ■ للإغلاق"
            } else {
                "اضغط على الكرة العائمة للإرسال أو الإيقاف"
            }

            val ready = CompletableDeferred<Boolean>()
            sessionReadyDeferred = ready

            val launched = runCatching {
                val i = Intent(context, OrbMicBridgeActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    )
                }
                context.startActivity(i)
                true
            }.getOrElse {
                Log.w("OrbMicCapture", "Failed to launch bridge activity: ${it.message}")
                false
            }

            if (!launched) {
                if (sessionReadyDeferred === ready) sessionReadyDeferred = null
                return false
            }

            val ok = withTimeoutOrNull(1_600L) { ready.await() } ?: false
            if (sessionReadyDeferred === ready) sessionReadyDeferred = null
            return ok
        }

        fun updateSessionStatus(statusText: String) {
            instanceRef?.get()?.updateNotification(statusText)
        }

        /**
         * Captures one utterance inside the active foreground session (without stopping the service).
         * Falls back to direct capture if the foreground service is no longer active.
         */
        suspend fun recordUtteranceInSession(
            stopSignal: AtomicBoolean,
            notifStatus: String = "أسمعك الآن — قل أمرك",
            onAmplitude: (Float) -> Unit,
            onStatus: (String) -> Unit
        ): Result<ByteArray> {
            val svc = instanceRef?.get()
            if (svc == null || !svc.foregroundActive) {
                return AudioCaptureHelper.recordUtteranceWav(stopSignal, onAmplitude, onStatus)
            }
            val req = CaptureRequest(
                stopSignal = stopSignal,
                notifStatus = notifStatus,
                onAmplitude = onAmplitude,
                onStatus = onStatus
            )
            svc.startCaptureJob(req)
            return try {
                req.result.await()
            } catch (ce: CancellationException) {
                req.stopSignal.set(true)
                svc.captureJob?.cancel()
                if (activeRequest === req) activeRequest = null
                throw ce
            }
        }

        fun endSession() {
            activeRequest?.stopSignal?.set(true)
            activeRequest?.result?.cancel()
            activeRequest = null
            sessionReadyDeferred?.let { if (!it.isCompleted) it.complete(false) }
            sessionReadyDeferred = null
            notifyBridgeReady()
            instanceRef?.get()?.stopSelfSafely()
        }
    }
}
