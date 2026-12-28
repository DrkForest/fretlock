package com.drkforest.fretlock

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drkforest.fretlock.audio.AudioEngine
import com.drkforest.fretlock.audio.NoiseGateConfig
import com.drkforest.fretlock.audio.NoiseGateConfigStore
import com.drkforest.fretlock.ui.FretLockTheme
import com.drkforest.fretlock.ui.TunerScreen

class MainActivity : ComponentActivity() {
    private val audioEngine = AudioEngine()
    private lateinit var noiseGateConfigStore: NoiseGateConfigStore

    private var permissionGranted by mutableStateOf(false)
    private var permissionDenied by mutableStateOf(false)
    private var isForeground = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionGranted = granted
        permissionDenied = !granted
        if (granted && isForeground) {
            startEngine()
        } else {
            stopEngine()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionGranted = hasRecordPermission()
        permissionDenied = savedInstanceState?.getBoolean(KEY_PERMISSION_DENIED) ?: false
        if (permissionGranted) permissionDenied = false

        noiseGateConfigStore = NoiseGateConfigStore(applicationContext)
        audioEngine.setNoiseGateConfig(noiseGateConfigStore.load())

        setContent {
            val pitch by audioEngine.pitch.collectAsStateWithLifecycle()
            val status by audioEngine.status.collectAsStateWithLifecycle()
            val signalRms by audioEngine.signalLevel.collectAsStateWithLifecycle()
            val noiseGateConfig by audioEngine.noiseGateConfig.collectAsStateWithLifecycle()
            val effectiveThresholdDb by audioEngine.effectiveThresholdDb.collectAsStateWithLifecycle()
            val gateOpen by audioEngine.gateOpen.collectAsStateWithLifecycle()
            FretLockTheme {
                TunerScreen(
                    pitch = pitch,
                    status = status,
                    signalRms = signalRms,
                    noiseGateConfig = noiseGateConfig,
                    effectiveThresholdDb = effectiveThresholdDb,
                    gateOpen = gateOpen,
                    permissionGranted = permissionGranted,
                    permissionDenied = permissionDenied,
                    onRequestPermission = ::requestRecordPermission,
                    onOpenSettings = ::openAppSettings,
                    onRetry = ::restartEngine,
                    onNoiseGateConfigChange = ::updateNoiseGateConfig,
                )
            }
        }

        if (savedInstanceState == null && !permissionGranted) {
            requestRecordPermission()
        }
    }

    override fun onStart() {
        super.onStart()
        isForeground = true
        permissionGranted = hasRecordPermission()
        if (permissionGranted) {
            permissionDenied = false
            startEngine()
        } else {
            stopEngine()
        }
    }

    override fun onStop() {
        isForeground = false
        stopEngine()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_PERMISSION_DENIED, permissionDenied)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        audioEngine.stop()
        super.onDestroy()
    }

    private fun startEngine() {
        if (!permissionGranted || !isForeground) return
        audioEngine.start()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun stopEngine() {
        audioEngine.stop()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun restartEngine() {
        stopEngine()
        startEngine()
    }

    private fun updateNoiseGateConfig(config: NoiseGateConfig) {
        audioEngine.setNoiseGateConfig(config)
        noiseGateConfigStore.save(config)
    }

    private fun requestRecordPermission() {
        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName"),
        )
        startActivity(intent)
    }

    private fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val KEY_PERMISSION_DENIED = "permission_denied"
    }
}
