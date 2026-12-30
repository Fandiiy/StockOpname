package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.theme.MonoStyle
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun BarcodeScannerOverlay(
    title: String,
    subtitle: String,
    showQuickModeToggle: Boolean,
    quickIncrementEnabled: Boolean,
    onToggleQuickMode: (Boolean) -> Unit = {},
    lastScanFeedback: String? = null,
    isCodeKnown: ((String) -> Boolean)? = null,
    onCodeDetected: (String) -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequested) {
            permissionRequested = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var soundEnabled by remember { mutableStateOf(true) }
    var qrOnlyMode by remember { mutableStateOf(false) }
    var galleryError by remember { mutableStateOf<String?>(null) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var currentZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusTriggerId by remember { mutableLongStateOf(0L) }
    var manualCode by remember { mutableStateOf("") }
    var lastCode by remember { mutableStateOf("") }
    var lastTimestamp by remember { mutableLongStateOf(0L) }

    LaunchedEffect(focusTriggerId) {
        if (focusTriggerId > 0L) {
            delay(1200L)
            focusPoint = null
        }
    }

    LaunchedEffect(galleryError) {
        if (galleryError != null) {
            delay(3500L)
            galleryError = null
        }
    }

    val toneGenerator = remember {
        runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85) }.getOrNull()
    }
    DisposableEffect(toneGenerator) {
        onDispose {
            runCatching { toneGenerator?.release() }
        }
    }

    val submitCode: (String, Boolean) -> Unit = { raw, fromCamera ->
        val trimmed = raw.trim()
        val now = SystemClock.elapsedRealtime()
        val shouldDebounce = fromCamera && trimmed == lastCode && (now - lastTimestamp) < 1300L
        if (trimmed.isNotEmpty() && !shouldDebounce) {
            lastCode = trimmed
            lastTimestamp = now
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (soundEnabled) {
                val known = isCodeKnown?.invoke(trimmed) ?: true
                val tone = if (known) ToneGenerator.TONE_PROP_BEEP else ToneGenerator.TONE_PROP_NACK
                runCatching { toneGenerator?.startTone(tone, if (known) 100 else 220) }
            }
            onCodeDetected(trimmed)
        }
    }

    val galleryScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val image = InputImage.fromFilePath(context, uri)
            val client = BarcodeScanning.getClient(buildScannerOptions(qrOnly = qrOnlyMode))
            client.process(image)
                .addOnSuccessListener { barcodes ->
                    val raw = barcodes.firstNotNullOfOrNull { it.rawValue }
                    if (!raw.isNullOrBlank()) {
                        galleryError = null
                        submitCode(raw, false)
                    } else {
                        galleryError = if (qrOnlyMode) {
                            "QR Code tidak terdeteksi di foto yang dipilih."
                        } else {
                            "QR Code / Barcode tidak terdeteksi di foto yang dipilih."
                        }
                    }
                }
                .addOnFailureListener {
                    galleryError = "Gagal memindai gambar dari galeri."
                }
                .addOnCompleteListener {
                    runCatching { client.close() }
                }
        } catch (_: Exception) {
            galleryError = "Tidak dapat membuka foto yang dipilih."
        }
    }

    Surface(
        color = Color(0xFF070D19),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (hasCameraPermission) {
                CameraBarcodePreview(
                    torchEnabled = torchEnabled,
                    qrOnly = qrOnlyMode,
                    onCameraReady = { cam ->
                        cameraRef = cam
                        hasFlashUnit = cam.cameraInfo.hasFlashUnit()
                        val zs = cam.cameraInfo.zoomState.value
                        if (zs != null) {
                            currentZoom = zs.zoomRatio
                            maxZoom = zs.maxZoomRatio
                        }
                    },
                    onZoomChanged = { ratio, max ->
                        currentZoom = ratio
                        maxZoom = max
                    },
                    onFocusTapped = { point ->
                        focusPoint = point
                        focusTriggerId = SystemClock.elapsedRealtime()
                    },
                    onBarcodeScanned = { code -> submitCode(code, true) },
                    modifier = Modifier.fillMaxSize()
                )
                // Dark scrim framing the central scan zone
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.28f))
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(20.dp)
                                .size(38.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = stringResource(R.string.camera_permission_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.camera_permission_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.testTag("grant_camera_permission_button")
                    ) {
                        Text(stringResource(R.string.grant_permission))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Anda tetap dapat mengetik Item Code atau barcode manual di bawah.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Focus reticle ring on tap-to-focus
            focusPoint?.let { pt ->
                val ringPx = with(LocalDensity.current) { 32.dp.roundToPx() }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = pt.x.roundToInt() - ringPx,
                                y = pt.y.roundToInt() - ringPx
                            )
                        }
                        .size(64.dp)
                        .border(2.dp, Color(0xFF2DD4BF), CircleShape)
                )
            }

            // Central laser target box + zoom pills + hint
            if (hasCameraPermission) {
                val transition = rememberInfiniteTransition(label = "laser_scan")
                val progress by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1800, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "laser_pos"
                )
                val boxWidth = if (qrOnlyMode) 236.dp else 276.dp
                val boxHeight = if (qrOnlyMode) 236.dp else 184.dp
                val laserTravel = if (qrOnlyMode) 210.dp else 158.dp
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier.size(width = boxWidth, height = boxHeight)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Transparent,
                            border = BorderStroke(
                                2.5.dp,
                                if (qrOnlyMode) Color(0xFF2DD4BF) else MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.fillMaxSize()
                        ) {}
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 16.dp)
                                .offset {
                                    IntOffset(
                                        x = 0,
                                        y = (progress * laserTravel.toPx()).roundToInt() + 12.dp.roundToPx()
                                    )
                                }
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF2DD4BF))
                        )
                    }

                    if (maxZoom > 1.05f) {
                        val zoomSteps = remember(maxZoom) {
                            listOf(1f, 1.5f, 2f).filter { it <= maxZoom + 0.05f }
                        }
                        if (zoomSteps.size > 1) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF0F172A).copy(alpha = 0.8f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    zoomSteps.forEach { target ->
                                        val isSelected = abs(currentZoom - target) < 0.2f
                                        val label = if (target == 1.5f) "1.5×" else "${target.roundToInt()}×"
                                        ZoomPill(
                                            label = label,
                                            selected = isSelected,
                                            onClick = {
                                                val clamped = target.coerceAtMost(maxZoom)
                                                runCatching { cameraRef?.cameraControl?.setZoomRatio(clamped) }
                                                currentZoom = clamped
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "Ketuk layar untuk fokus • Gunakan zoom untuk kode kecil",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .background(Color(0xFF0F172A).copy(alpha = 0.55f), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

            // Top bar overlay
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FilledTonalIconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("scanner_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Tutup scanner"
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalIconButton(
                            onClick = {
                                try {
                                    galleryScannerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                } catch (_: Exception) {
                                    galleryError = "Pemilih foto tidak tersedia di perangkat ini."
                                }
                            },
                            modifier = Modifier.testTag("scanner_gallery_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = "Scan QR atau Barcode dari galeri"
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { soundEnabled = !soundEnabled },
                            modifier = Modifier.testTag("scanner_sound_button")
                        ) {
                            Icon(
                                imageVector = if (soundEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                contentDescription = if (soundEnabled) "Bisukan suara scan" else "Aktifkan suara scan"
                            )
                        }
                        if (hasFlashUnit || cameraRef == null) {
                            FilledTonalIconButton(
                                onClick = {
                                    if (hasFlashUnit) {
                                        val next = !torchEnabled
                                        torchEnabled = next
                                        runCatching { cameraRef?.cameraControl?.enableTorch(next) }
                                    }
                                },
                                enabled = hasCameraPermission && hasFlashUnit,
                                modifier = Modifier.testTag("scanner_torch_button")
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                    contentDescription = if (torchEnabled) "Matikan senter" else "Nyalakan senter"
                                )
                            }
                        }
                    }
                }

                // Scan format mode selector: All (QR + 1D) vs QR Only (square viewfinder)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF0F172A).copy(alpha = 0.82f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        Row(modifier = Modifier.padding(4.dp)) {
                            ModePill(
                                label = "Semua (QR + 1D)",
                                selected = !qrOnlyMode,
                                onClick = { qrOnlyMode = false }
                            )
                            ModePill(
                                label = "Khusus QR",
                                selected = qrOnlyMode,
                                onClick = { qrOnlyMode = true }
                            )
                        }
                    }
                }

                if (showQuickModeToggle) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF0F172A).copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Row(modifier = Modifier.padding(4.dp)) {
                                ModePill(
                                    label = "Baris Baru (1)",
                                    selected = quickIncrementEnabled,
                                    onClick = { onToggleQuickMode(true) }
                                )
                                ModePill(
                                    label = "Atur Jumlah",
                                    selected = !quickIncrementEnabled,
                                    onClick = { onToggleQuickMode(false) }
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = !galleryError.isNullOrBlank(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF78350F).copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, Color(0xFFFBBF24)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCode2,
                                contentDescription = null,
                                tint = Color(0xFFFBBF24),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = galleryError.orEmpty(),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                maxLines = 2
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = !lastScanFeedback.isNullOrBlank(),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF064E3B).copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, Color(0xFF34D399)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF34D399),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = lastScanFeedback.orEmpty(),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                maxLines = 2
                            )
                        }
                    }
                }
            }

            // Bottom manual barcode / SKU entry bar
            Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = Color(0xFF0F172A).copy(alpha = 0.94f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Input Manual Item Code / QR",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualCode,
                            onValueChange = { manualCode = it.take(106) },
                            placeholder = {
                                Text(
                                    stringResource(R.string.manual_barcode_hint),
                                    color = Color.White.copy(alpha = 0.48f)
                                )
                            },
                            singleLine = true,
                            textStyle = MonoStyle.copy(color = Color.White),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF2DD4BF),
                                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                cursorColor = Color(0xFF2DD4BF)
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    if (manualCode.isNotBlank()) {
                                        submitCode(manualCode, false)
                                        manualCode = ""
                                    }
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("scanner_manual_input")
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            IconButton(
                                onClick = {
                                    if (manualCode.isNotBlank()) {
                                        submitCode(manualCode, false)
                                        manualCode = ""
                                    }
                                },
                                modifier = Modifier
                                    .size(52.dp)
                                    .testTag("scanner_manual_submit")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Cari kode",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        onClick = onClick,
        modifier = Modifier.minimumInteractiveComponentSize()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun ZoomPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        onClick = onClick,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("scanner_zoom_${label.replace('×', 'x')}")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) Color.White else Color.White.copy(alpha = 0.8f),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

private fun buildScannerOptions(qrOnly: Boolean): BarcodeScannerOptions {
    val builder = BarcodeScannerOptions.Builder()
    if (qrOnly) {
        builder.setBarcodeFormats(Barcode.FORMAT_QR_CODE)
    } else {
        builder.setBarcodeFormats(
            Barcode.FORMAT_QR_CODE,
            Barcode.FORMAT_CODE_128,
            Barcode.FORMAT_CODE_39,
            Barcode.FORMAT_CODE_93,
            Barcode.FORMAT_EAN_13,
            Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_UPC_A,
            Barcode.FORMAT_UPC_E,
            Barcode.FORMAT_ITF
        )
    }
    return builder.build()
}

private class ManagedBarcodeScanner(val client: BarcodeScanner) {
    private val inFlight = AtomicInteger(0)
    private val retiring = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)

    fun tryAcquire(): Boolean {
        while (true) {
            if (retiring.get()) return false
            val current = inFlight.get()
            if (inFlight.compareAndSet(current, current + 1)) {
                if (retiring.get()) {
                    release()
                    return false
                }
                return true
            }
        }
    }

    fun release() {
        val remaining = inFlight.decrementAndGet()
        if (remaining <= 0 && retiring.get()) {
            closeOnce()
        }
    }

    fun retire() {
        retiring.set(true)
        if (inFlight.get() <= 0) {
            closeOnce()
        }
    }

    private fun closeOnce() {
        if (closed.compareAndSet(false, true)) {
            runCatching { client.close() }
        }
    }
}

@Suppress("UnsafeOptInUsageError")
@Composable
private fun CameraBarcodePreview(
    torchEnabled: Boolean,
    qrOnly: Boolean,
    onCameraReady: (Camera) -> Unit,
    onZoomChanged: (currentRatio: Float, maxRatio: Float) -> Unit,
    onFocusTapped: (Offset) -> Unit,
    onBarcodeScanned: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scannerRef = remember { AtomicReference<ManagedBarcodeScanner?>(null) }

    DisposableEffect(qrOnly) {
        val managed = ManagedBarcodeScanner(
            BarcodeScanning.getClient(buildScannerOptions(qrOnly = qrOnly))
        )
        scannerRef.getAndSet(managed)?.retire()
        onDispose {
            scannerRef.compareAndSet(managed, null)
            managed.retire()
        }
    }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }

    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(previewView) {
        var wasScaling = false
        val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    wasScaling = true
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val cam = activeCamera ?: return false
                    val state = cam.cameraInfo.zoomState.value ?: return false
                    val next = (state.zoomRatio * detector.scaleFactor)
                        .coerceIn(state.minZoomRatio, state.maxZoomRatio)
                    runCatching { cam.cameraControl.setZoomRatio(next) }
                    onZoomChanged(next, state.maxZoomRatio)
                    return true
                }
            }
        )
        previewView.setOnTouchListener { view, event ->
            scaleDetector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                if (!wasScaling && !scaleDetector.isInProgress) {
                    val cam = activeCamera
                    if (cam != null) {
                        runCatching {
                            val factory = previewView.meteringPointFactory
                            val point = factory.createPoint(event.x, event.y)
                            val action = FocusMeteringAction.Builder(
                                point,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                            )
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build()
                            cam.cameraControl.startFocusAndMetering(action)
                            onFocusTapped(Offset(event.x, event.y))
                        }
                    }
                    view.performClick()
                }
                wasScaling = false
            }
            true
        }
        onDispose {
            previewView.setOnTouchListener(null)
        }
    }

    DisposableEffect(Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                boundProvider = cameraProvider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val resolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { imageProxy ->
                    val mediaImage = imageProxy.image
                    val managed = scannerRef.get()
                    if (mediaImage != null && managed != null && managed.tryAcquire()) {
                        try {
                            val image = InputImage.fromMediaImage(
                                mediaImage,
                                imageProxy.imageInfo.rotationDegrees
                            )
                            managed.client.process(image)
                                .addOnSuccessListener { barcodes: List<Barcode> ->
                                    val raw = barcodes.firstNotNullOfOrNull { it.rawValue }
                                    if (!raw.isNullOrBlank()) {
                                        onBarcodeScanned(raw)
                                    }
                                }
                                .addOnFailureListener { e ->
                                    Log.w("Scanner", "QR/Barcode scan gagal", e)
                                }
                                .addOnCompleteListener {
                                    managed.release()
                                    runCatching { imageProxy.close() }
                                }
                        } catch (e: Exception) {
                            Log.w("Scanner", "QR/Barcode frame gagal diproses", e)
                            managed.release()
                            runCatching { imageProxy.close() }
                        }
                    } else {
                        runCatching { imageProxy.close() }
                    }
                }
                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                activeCamera = camera
                if (camera.cameraInfo.hasFlashUnit()) {
                    runCatching { camera.cameraControl.enableTorch(torchEnabled) }
                }
                onCameraReady(camera)
            } catch (e: Exception) {
                Log.e("Scanner", "Gagal mengikat kamera", e)
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            activeCamera = null
            try {
                boundProvider?.unbindAll()
            } catch (_: Exception) {
            }
            scannerRef.getAndSet(null)?.retire()
            executor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}
