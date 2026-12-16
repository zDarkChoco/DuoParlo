package com.duoparlo

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.duoparlo.state.DuoParloViewModel
import com.duoparlo.ui.DuoParloScreen
import com.duoparlo.ui.theme.DuoParloTheme

class MainActivity : ComponentActivity() {

    private val viewModel: DuoParloViewModel by viewModels()

    private var hasRequestedMicPermission: Boolean = false

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasRequestedMicPermission = true
        val permanentlyDenied = !granted &&
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        viewModel.onMicPermissionResult(
            granted = granted,
            permanentlyDenied = permanentlyDenied,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hasRequestedMicPermission =
            savedInstanceState?.getBoolean(KEY_REQUESTED_MIC_PERMISSION) ?: false

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        enableEdgeToEdge()

        setContent {
            DuoParloTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                DuoParloScreen(
                    uiState = uiState,
                    onStartListening = viewModel::onStartListening,
                    onLockHandsFree = viewModel::onLockHandsFree,
                    onStopListening = viewModel::onStopListening,
                    onSwapLanguages = viewModel::onSwapLanguages,
                    onSelectLanguagePair = viewModel::onSelectLanguagePair,
                    onSelectSpeechEngine = viewModel::onSelectSpeechEngine,
                    onClearHistory = viewModel::onClearHistory,
                    onOpenLanguageManager = viewModel::onOpenLanguageManager,
                    onDismissLanguageManager = viewModel::onDismissLanguageManager,
                    onDownloadSpeechEngine = viewModel::onDownloadSpeechEngine,
                    onCancelSpeechDownload = viewModel::onCancelSpeechDownload,
                    onDeleteSpeechEngine = viewModel::onDeleteSpeechEngine,
                    onDownloadLanguagePack = viewModel::onDownloadLanguagePack,
                    onCancelLanguageDownload = viewModel::onCancelLanguageDownload,
                    onDeleteLanguagePack = viewModel::onDeleteLanguagePack,
                    onRequestMicPermission = ::requestMicPermission,
                    onOpenAppSettings = ::openAppSettings,
                    onDismissError = viewModel::onDismissError,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncMicPermissionState()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_REQUESTED_MIC_PERMISSION, hasRequestedMicPermission)
    }

    private fun syncMicPermissionState() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        val permanentlyDenied = !granted &&
            (hasRequestedMicPermission || viewModel.uiState.value.permissionPermanentlyDenied) &&
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        viewModel.onMicPermissionResult(
            granted = granted,
            permanentlyDenied = permanentlyDenied,
        )
    }

    private fun requestMicPermission() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.onMicPermissionResult(granted = true, permanentlyDenied = false)
        } else {
            hasRequestedMicPermission = true
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        )
        startActivity(intent)
    }

    private companion object {
        const val KEY_REQUESTED_MIC_PERMISSION = "requested_mic_permission"
    }
}
