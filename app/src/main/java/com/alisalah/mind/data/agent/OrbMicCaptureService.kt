package com.alisalah.mind.data.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
 * Short-lived foreground service (`foregroundServiceType="microphone"`) started via
 * [OrbMicBridgeActivity] when the floating orb captures audio from outside the app.
 *
 * On Android 14–16 (targetSdk 36), calling AudioRecord directly from a background
 * AccessibilityService without an active microphone FGS causes the OS to silently
 * deliver all-zero PCM buffers while still logging microphone access.
 */
class OrbMicCaptureService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var captureJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instanceRef = WeakReference(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            captureJob?.cancel()
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val req = activeRequest
        val fgOk = startForegroundSafe()
        notifyBridgeReady()
        req?.foregroundReady?.complete(fgOk)

        if (req == null) {
            stopSelfSafely()
            return START_NOT_STICKY
        }

        captureJob?.cancel()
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
                stopSelfSafely()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSafe(): Boolean {
        val notif = buildNotification()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            Log.d("OrbMicCapture", "Started microphone foreground service")
            true
        }.getOrElse {
            Log.w("OrbMicCapture", "startForeground(microphone) failed: ${it.message}")
            false
        }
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

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("يزن يستمع لك الآن...")
            .setContentText("اضغط على الكرة العائمة للإرسال أو الإيقاف")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun stopSelfSafely() {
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
        activeRequest?.let { req ->
            if (!req.foregroundReady.isCompleted) req.foregroundReady.complete(false)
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
        val onAmplitude: (Float) -> Unit,
        val onStatus: (String) -> Unit,
        val foregroundReady: CompletableDeferred<Boolean> = CompletableDeferred(),
        val result: CompletableDeferred<Result<ByteArray>> = CompletableDeferred()
    )

    companion object {
        private const val CHANNEL_ID = "orb_mic_capture_channel"
        private const val NOTIF_ID = 4099
        private const val ACTION_CANCEL = "com.alisalah.mind.orb_mic.CANCEL"

        @Volatile
        private var instanceRef: WeakReference<OrbMicCaptureService>? = null

        @Volatile
        private var activeRequest: CaptureRequest? = null

        @Volatile
        var onBridgeCanFinish: (() -> Unit)? = null

        private fun notifyBridgeReady() {
            val cb = onBridgeCanFinish
            onBridgeCanFinish = null
            cb?.invoke()
        }

        fun notifyBridgeLaunchFailed() {
            activeRequest?.foregroundReady?.complete(false)
            notifyBridgeReady()
        }

        fun cancelActiveCapture() {
            activeRequest?.stopSignal?.set(true)
            activeRequest?.result?.cancel()
            activeRequest = null
            notifyBridgeReady()
            instanceRef?.get()?.stopSelfSafely()
        }

        /**
         * Launches the zero-animation translucent bridge activity so Android 14–16 grants
         * `PROCESS_CAPABILITY_FOREGROUND_MICROPHONE` to [OrbMicCaptureService], then awaits the WAV.
         * Falls back to direct capture if the bridge cannot start.
         */
        suspend fun captureWithForegroundService(
            context: Context,
            stopSignal: AtomicBoolean,
            onAmplitude: (Float) -> Unit,
            onStatus: (String) -> Unit
        ): Result<ByteArray> {
            val req = CaptureRequest(
                stopSignal = stopSignal,
                onAmplitude = onAmplitude,
                onStatus = onStatus
            )
            activeRequest = req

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
                activeRequest = null
                return AudioCaptureHelper.recordUtteranceWav(stopSignal, onAmplitude, onStatus)
            }

            val fgReady = withTimeoutOrNull(1_600L) { req.foregroundReady.await() } ?: false
            if (!fgReady) {
                Log.w("OrbMicCapture", "Microphone FGS did not confirm in time; falling back to direct capture")
                if (activeRequest === req) activeRequest = null
                cancelActiveCapture()
                return AudioCaptureHelper.recordUtteranceWav(stopSignal, onAmplitude, onStatus)
            }

            return try {
                req.result.await()
            } catch (ce: CancellationException) {
                req.stopSignal.set(true)
                if (activeRequest === req) activeRequest = null
                instanceRef?.get()?.stopSelfSafely()
                throw ce
            }
        }
    }
}
