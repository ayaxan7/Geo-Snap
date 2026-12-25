package com.patashot.myapp.presentation.camera

import android.annotation.SuppressLint
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patashot.myapp.R
import com.patashot.myapp.presentation.camera.components.CameraBottomControls
import com.patashot.myapp.presentation.camera.components.CameraTopBar
import com.patashot.myapp.presentation.camera.components.CountdownOverlay
import com.patashot.myapp.presentation.camera.components.RecordingTimestampPill
import com.patashot.myapp.presentation.camera.components.TimerWheelPicker
import com.patashot.myapp.presentation.sharing.shareMediaChooser

@SuppressLint("LocalContextGetResourceValueCall", "UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun CameraScreen(
    mode: CameraMode,
    onBack: () -> Unit,
    onGallery: () -> Unit = {},
    onTemplatesClick: () -> Unit = {},
    viewModel: CameraViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var currentMode by remember(mode) { mutableStateOf(mode) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.checkLocationEnabled()
    }

    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val engine = remember(context) { CameraXController(context.applicationContext) }

    val hasCameraPermission =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    val shareLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        onBack() // Or whatever post-share behavior you want
    }

    LaunchedEffect(previewView, lifecycleOwner, currentMode) {
        if (!hasCameraPermission) {
            viewModel.reportError(CameraError.CAMERA_PERMISSION)
            return@LaunchedEffect
        }
        try {
            engine.bind(previewView, lifecycleOwner, uiState.lensFacing, currentMode)
            viewModel.attachEngine(engine)
            viewModel.onCameraReady()
        } catch (e: Throwable) {
            viewModel.reportError(CameraError.INIT_FAILED)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            engine.release()
            viewModel.detachEngine()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is CameraEvent.MediaSaved -> {
                    // No snackbar confirmation as per user requirement
                }
                is CameraEvent.QuickShareRequested -> {
                    Uri.parse(event.uri)?.let {
                        shareMediaChooser(context, it, isVideo = false)?.let(shareLauncher::launch)
                    }
                }
                is CameraEvent.SharePrepared -> {
                    Uri.parse(event.uri)?.let { uri ->
                        shareMediaChooser(context, uri, isVideo = event.isVideo)
                            ?.let(shareLauncher::launch)
                    }
                }
            }
        }
    }

    val currentErrorMessage = uiState.error?.stringRes()?.let(context::getString)
    LaunchedEffect(currentErrorMessage) {
        if (currentErrorMessage != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = context.getString(
                    R.string.camera_error_snackbar,
                    currentErrorMessage
                )
            )
            Log.d("CameraScreen", "Error: $currentErrorMessage")
            viewModel.clearError()
        }
    }

    if (uiState.showLocationDialog) {
        LocationDisabledDialog(
            onTurnOn = {
                viewModel.dismissLocationDialog()
                openLocationSettings(context)
            },
            onDismiss = viewModel::dismissLocationDialog
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            var showTimerPicker by remember { mutableStateOf(false) }

            // Full-bleed camera preview
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val zoomChange = event.calculateZoom()
                                if (zoomChange != 1f) {
                                    viewModel.zoomBy(zoomChange)
                                    event.changes.fastForEach { it.consume() }
                                }
                            } while (event.changes.fastAny { it.pressed })
                        }
                    }
            )

            val bannerError = currentErrorMessage
            if (!uiState.isReady && bannerError != null) {
                CameraUnavailableBanner(
                    text = bannerError,
                    modifier = Modifier.align(Alignment.TopCenter).padding(16.dp)
                )
            }

            // Top bar overlay
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.systemBars),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CameraTopBar(
                    mode = currentMode,
                    flashEnabled = uiState.flashEnabled,
                    hasFlash = uiState.hasFlash,
                    onBack = onBack,
                    onFlash = viewModel::toggleFlash,
                    onTemplatesClick = onTemplatesClick,
                    onTimerClick = { showTimerPicker = true }
                )

                if (currentMode == CameraMode.VIDEO && uiState.isRecording) {
                    RecordingTimestampPill(elapsedMs = uiState.recordingElapsedMs)
                }
            }

            // Bottom overlays: location card above the controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.systemBars)
            ) {
                GeoTagCard(
                    content = uiState.toGeoTagCardContent(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )

                CameraBottomControls(
                    uiState = uiState,
                    mode = currentMode,
                    onModeSelected = { newMode ->
                        currentMode = newMode
                        viewModel.setMode(newMode)
                    },
                    onCapture = {
                        when (currentMode) {
                            CameraMode.PHOTO, CameraMode.QUICK_SHARE -> viewModel.capturePhoto()
                            CameraMode.VIDEO -> if (uiState.isRecording) {
                                viewModel.stopRecording()
                            } else {
                                viewModel.startRecording()
                            }
                        }
                    },
                    onFlip = viewModel::flipLensFacing,
                    onGallery = onGallery
                )
            }

            if (uiState.countdownSeconds != null) {
                CountdownOverlay(
                    seconds = uiState.countdownSeconds,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            if (showTimerPicker) {
                TimerWheelPicker(
                    selectedSeconds = uiState.timerSeconds,
                    onConfirm = { seconds ->
                        viewModel.setTimerSeconds(seconds)
                        showTimerPicker = false
                    },
                    onDismiss = { showTimerPicker = false }
                )
            }
        }
    }
}


@Composable
private fun CameraUnavailableBanner(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 420.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
private fun LocationDisabledDialog(
    onTurnOn: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.location_dialog_title)) },
        text = { Text(stringResource(R.string.location_dialog_message)) },
        confirmButton = {
            TextButton(onClick = onTurnOn) {
                Text(stringResource(R.string.location_dialog_turn_on))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.location_dialog_not_now))
            }
        }
    )
}

private fun openLocationSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
}
