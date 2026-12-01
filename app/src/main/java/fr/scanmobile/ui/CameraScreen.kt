package fr.scanmobile.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import fr.scanmobile.imaging.QuadMath
import fr.scanmobile.imaging.SheetDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/** Résultat de l'analyse d'une image de l'aperçu. */
private class Detection(val corners: FloatArray?, val time: Long)

private const val AUTO_STABLE_MS = 1100L

/**
 * Scanner maison : la caméra reste ouverte. Chaque photo est recadrée automatiquement
 * en arrière-plan ; « Terminer » mène aux pages pour vérifier.
 */
@Composable
fun CameraScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        asked = true
    }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(Manifest.permission.CAMERA)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (granted) {
            CameraContent(vm)
        } else {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "ScanMobile a besoin de l'appareil photo pour scanner tes feuilles.",
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = {
                    if (asked) {
                        // Refus définitif : il faut passer par les réglages d'Android
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    } else {
                        launcher.launch(Manifest.permission.CAMERA)
                    }
                }) { Text(if (asked) "Ouvrir les réglages" else "Autoriser") }
                TextButton(onClick = { vm.scanWithGoogle() }) { Text("Utiliser le scanner Google", color = Color.White) }
                TextButton(onClick = { vm.back() }) { Text("Annuler", color = Color.White) }
            }
        }
        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 130.dp),
        )
    }
}

@Composable
private fun CameraContent(vm: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val detections = remember { MutableStateFlow(Detection(null, 0)) }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var torch by remember { mutableStateOf(false) }
    var shooting by remember { mutableStateOf(false) }

    // Contour lissé (coordonnées normalisées de l'image droite) et état de la capture auto
    var corners by remember { mutableStateOf<FloatArray?>(null) }
    var lastSeen by remember { mutableLongStateOf(0L) }
    var stableSince by remember { mutableLongStateOf(0L) }
    var armed by remember { mutableStateOf(true) }
    var lastShotCorners by remember { mutableStateOf<FloatArray?>(null) }
    var lastShotTime by remember { mutableLongStateOf(0L) }
    var autoProgress by remember { mutableFloatStateOf(0f) }
    val flash = remember { Animatable(0f) }

    val isReplace = vm.isReplacing

    // Lu au moment de l'appel (et pas figé à l'ouverture de l'écran) : sert aussi à la capture auto
    fun canShootNow() = !shooting && imageCapture != null && !(vm.isReplacing && vm.capturedInSession > 0)
    val canShoot = canShootNow()

    fun shoot() {
        val capture = imageCapture ?: return
        if (!canShootNow()) return
        shooting = true
        val live = corners
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            flash.snapTo(0.75f)
            flash.animateTo(0f, tween(260))
        }
        capture.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val bytes = image.planes[0].buffer.let { b -> ByteArray(b.remaining()).also { b.get(it) } }
                    val rotation = image.imageInfo.rotationDegrees
                    image.close()
                    shooting = false
                    vm.onPhotoCaptured(bytes, rotation, live)
                }

                override fun onError(exception: ImageCaptureException) {
                    shooting = false
                    vm.notify("Photo ratée : ${exception.message}")
                }
            },
        )
    }

    // Démarrage de la caméra
    LaunchedEffect(Unit) {
        try {
            val provider = cameraProvider(context)
            fun ratio43() = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            val preview = Preview.Builder().setResolutionSelector(ratio43().build()).build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            val capture = ImageCapture.Builder()
                .setResolutionSelector(ratio43().build())
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ratio43()
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                        )
                        .build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor) { image -> analyzeFrame(image, detections) }
            provider.unbindAll()
            camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
            imageCapture = capture
        } catch (e: Exception) {
            cameraError = "Caméra indisponible : ${e.message ?: e.javaClass.simpleName}"
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    // Contour en direct + capture automatique quand la feuille ne bouge plus
    LaunchedEffect(Unit) {
        detections.collect { d ->
            val now = d.time
            val c = d.corners
            if (c != null) {
                val smoothed = QuadMath.smooth(corners, c)
                val moved = corners?.let { QuadMath.maxShift(it, smoothed) } ?: 1f
                corners = smoothed
                lastSeen = now
                if (moved > 0.02f || stableSince == 0L) stableSince = now
                // Nouvelle feuille (ou feuille déplacée) depuis la dernière photo auto : on peut repartir
                if (!armed && (lastShotCorners == null || QuadMath.maxShift(lastShotCorners!!, smoothed) > 0.08f)) armed = true
            } else if (now - lastSeen > 350) {
                corners = null
                stableSince = 0L
                armed = true // feuille retirée : la suivante sera prise automatiquement
            }
            val stable = corners != null && stableSince > 0 && armed
            autoProgress = if (vm.autoCapture && stable) min(1f, (now - stableSince).toFloat() / AUTO_STABLE_MS) else 0f
            if (vm.autoCapture && stable && now - stableSince >= AUTO_STABLE_MS && now - lastShotTime > 1500 && canShootNow()) {
                armed = false
                lastShotCorners = corners
                lastShotTime = now
                shoot()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // Contour bleu de la feuille détectée
        Canvas(Modifier.fillMaxSize()) {
            val c = corners ?: return@Canvas
            // L'aperçu 4:3 est centré dans la vue (FIT_CENTER)
            val contentRatio = if (size.width < size.height) 3f / 4f else 4f / 3f
            val w = min(size.width, size.height * contentRatio)
            val h = w / contentRatio
            val left = (size.width - w) / 2
            val top = (size.height - h) / 2
            val pts = (0 until 4).map { Offset(left + c[2 * it] * w, top + c[2 * it + 1] * h) }
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                pts.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(path, Color(0xFF4F8DFF).copy(alpha = 0.22f))
            drawPath(path, Color(0xFF4F8DFF), style = Stroke(width = 4.dp.toPx()))
            pts.forEach { drawCircle(Color.White, 6.dp.toPx(), it) }
        }

        // Flash blanc à chaque photo
        if (flash.value > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flash.value)),
            )
        }

        // ----- Barre du haut -----
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.back() }) {
                    Icon(Icons.Default.Close, contentDescription = "Fermer", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
                CameraChip("Lampe", torch, enabled = camera?.cameraInfo?.hasFlashUnit() == true) {
                    torch = !torch
                    camera?.cameraControl?.enableTorch(torch)
                }
                Spacer(Modifier.width(8.dp))
                CameraChip("Auto", vm.autoCapture) { vm.toggleAutoCapture() }
                TextButton(onClick = { vm.scanWithGoogle() }) { Text("Google", color = Color.White) }
            }
            val hint = when {
                cameraError != null -> cameraError!!
                isReplace -> "Prends la page qui remplace l'ancienne"
                corners != null && vm.autoCapture -> "Feuille détectée — ne bouge plus…"
                corners != null -> "Feuille détectée — appuie pour prendre"
                vm.autoCapture -> "Auto : pose chaque feuille, la photo part toute seule"
                else -> "Cherche la feuille… un fond sombre aide beaucoup"
            }
            Text(
                hint,
                color = if (corners != null) Color(0xFF9EC1FF) else Color.White,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
            )
        }

        // ----- Barre du bas -----
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Dernière page prise + compteur
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                LastCapture(vm, onClick = { vm.finishCamera() })
            }

            // Déclencheur (anneau de progression en mode auto)
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(84.dp)) {
                if (autoProgress > 0f) {
                    CircularProgressIndicator(
                        progress = { autoProgress },
                        modifier = Modifier.size(84.dp),
                        color = Color(0xFF4F8DFF),
                        strokeWidth = 4.dp,
                    )
                }
                Box(
                    Modifier
                        .size(70.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(7.dp)
                        .clip(CircleShape)
                        .background(if (canShoot) Color.White else Color.Gray)
                        .clickable(enabled = canShoot) { shoot() },
                )
            }

            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                Button(
                    onClick = { vm.finishCamera() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text("Terminer", fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LastCapture(vm: MainViewModel, onClick: () -> Unit) {
    val file = vm.lastCapture
    val count = vm.capturedInSession
    if (count == 0) {
        Text("0 page", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelLarge)
        return
    }
    Box(Modifier.clickable(onClick = onClick)) {
        Box(
            Modifier
                .size(width = 52.dp, height = 70.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.DarkGray)
                .border(2.dp, Color.White, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (file != null) {
                AsyncImage(file, contentDescription = "Dernière page", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (vm.pendingCaptures > 0) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
            }
        }
        Surface(
            color = Color(0xFF4F8DFF),
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(0.dp),
        ) {
            Text(
                "$count",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CameraChip(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            labelColor = Color.White,
            selectedContainerColor = Color(0xFF4F8DFF),
            selectedLabelColor = Color.White,
        ),
    )
}

/** Analyse une image de l'aperçu : cherche la feuille sur le canal de luminance (Y), en petit. */
private fun analyzeFrame(image: ImageProxy, out: MutableStateFlow<Detection>) {
    try {
        val yPlane = image.planes[0]
        val yBuf = yPlane.buffer
        val step = max(1, max(image.width, image.height) / 240)
        val w = image.width / step
        val h = image.height / step
        val lum = IntArray(w * h)
        for (y in 0 until h) {
            val row = y * step * yPlane.rowStride
            for (x in 0 until w) lum[y * w + x] = yBuf.get(row + x * step * yPlane.pixelStride).toInt() and 0xFF
        }
        // Couleur (U = Cb, V = Cr, à demi-résolution) : distingue une feuille blanche d'une table claire
        var cb: IntArray? = null
        var cr: IntArray? = null
        if (image.planes.size >= 3) {
            val u = image.planes[1]
            val v = image.planes[2]
            cb = IntArray(w * h)
            cr = IntArray(w * h)
            for (y in 0 until h) {
                val uvY = (y * step) / 2
                for (x in 0 until w) {
                    val uvX = (x * step) / 2
                    cb[y * w + x] = u.buffer.get(uvY * u.rowStride + uvX * u.pixelStride).toInt() and 0xFF
                    cr[y * w + x] = v.buffer.get(uvY * v.rowStride + uvX * v.pixelStride).toInt() and 0xFF
                }
            }
        }
        val corners = SheetDetector.detectYuv(lum, cb, cr, w, h, maxArea = 0.98f)
            ?.let { QuadMath.rotate(it, image.imageInfo.rotationDegrees) }
        out.value = Detection(corners, System.currentTimeMillis())
    } catch (e: Exception) {
        out.value = Detection(null, System.currentTimeMillis())
    } finally {
        image.close()
    }
}

/** Attend que le service caméra soit prêt (sans bloquer l'écran). */
private suspend fun cameraProvider(context: Context): ProcessCameraProvider =
    suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                try {
                    cont.resume(future.get())
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }
