package com.alisalah.mind.data.agent

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Zero-flash translucent bridge Activity launched briefly from [MindAccessibilityService]
 * so Android 14–16 treats the app as visible while [OrbMicCaptureService] promotes itself
 * to `foregroundServiceType="microphone"`, then immediately finishes.
 */
class OrbMicBridgeActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var startedService = false
    private var finished = false
    private val safetyFinishRunnable = Runnable { finishNoAnim() }

    override fun onCreate(savedInstanceState: Bundle?) {
        disableTransitions()
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        if (startedService) return
        startedService = true

        OrbMicCaptureService.onBridgeCanFinish = {
            handler.post { finishNoAnim() }
        }
        handler.postDelayed(safetyFinishRunnable, 650L)

        runCatching {
            ContextCompat.startForegroundService(this, Intent(this, OrbMicCaptureService::class.java))
        }.onFailure {
            Log.w("OrbMicBridge", "startForegroundService failed: ${it.message}")
            OrbMicCaptureService.notifyBridgeLaunchFailed()
            finishNoAnim()
        }
    }

    private fun finishNoAnim() {
        if (finished || isFinishing) return
        finished = true
        handler.removeCallbacks(safetyFinishRunnable)
        OrbMicCaptureService.onBridgeCanFinish = null
        finish()
        disableTransitions()
    }

    private fun disableTransitions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(safetyFinishRunnable)
        OrbMicCaptureService.onBridgeCanFinish = null
        super.onDestroy()
    }
}
