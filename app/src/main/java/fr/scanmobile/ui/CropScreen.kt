package fr.scanmobile.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fr.scanmobile.imaging.BitmapUtils
import fr.scanmobile.imaging.SheetDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Recadrage : on déplace les 4 coins sur les bords de la feuille,
 * la perspective est corrigée automatiquement.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropScreen(vm: MainViewModel, pageId: String) {
    val page = vm.pages.firstOrNull { it.id == pageId }
    if (page == null) {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    // Image d'aperçu + détection automatique de la feuille
    val loaded by produceState<Pair<Bitmap, FloatArray?>?>(null, page.fileName) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val bmp = BitmapUtils.decodeScaled(vm.pageFile(page), 1600)
                bmp to detectSheet(bmp)
            }.getOrNull()
        }
    }
    // Coins normalisés (0..1) : haut-gauche, haut-droite, bas-droite, bas-gauche
    val full = listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f), Offset(0f, 1f))
    val corners = remember(page.fileName) { mutableStateListOf<Offset>().apply { addAll(full) } }
    var hint by remember { mutableStateOf("Place les 4 ronds sur les coins de la feuille") }

    fun setCorners(c: FloatArray) {
        corners.clear()
        for (i in 0 until 4) corners.add(Offset(c[2 * i], c[2 * i + 1]))
    }

    LaunchedEffect(loaded) {
        val detected = loaded?.second ?: return@LaunchedEffect
        setCorners(detected)
        hint = "Feuille détectée automatiquement : ajuste les coins si besoin"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.Default.Close, contentDescription = "Annuler") }
                },
                title = { Text("Rogner") },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = {
                        corners.clear(); corners.addAll(full)
                        hint = "Page entière : rien ne sera coupé"
                    }) { Text("Tout") }
                    TextButton(onClick = {
                        val detected = loaded?.second
                        if (detected != null) {
                            setCorners(detected)
                            hint = "Feuille détectée automatiquement : ajuste les coins si besoin"
                        } else {
                            hint = "Bord de la feuille non trouvé (fond trop clair ou déjà bien rogné) : place les coins à la main"
                        }
                    }) { Text("Détecter") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        val arr = FloatArray(8)
                        corners.forEachIndexed { i, c ->
                            arr[2 * i] = c.x
                            arr[2 * i + 1] = c.y
                        }
                        vm.cropPage(pageId, arr)
                    }) {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Valider")
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            val data = loaded
            if (data == null) {
                CircularProgressIndicator()
            } else {
                QuadEditor(data.first, corners)
            }
        }
        Text(
            hint,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(padding).padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

/** Cherche les coins de la feuille sur une version réduite de l'image. */
private fun detectSheet(bmp: Bitmap): FloatArray? {
    val scale = 320f / maxOf(bmp.width, bmp.height)
    val w = (bmp.width * scale).toInt().coerceAtLeast(16)
    val h = (bmp.height * scale).toInt().coerceAtLeast(16)
    val small = Bitmap.createScaledBitmap(bmp, w, h, true)
    val px = IntArray(w * h)
    small.getPixels(px, 0, w, 0, 0, w, h)
    if (small !== bmp) small.recycle()
    return SheetDetector.detect(px, w, h)
}

@Composable
private fun QuadEditor(bitmap: Bitmap, corners: MutableList<Offset>) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var imageRect by remember { mutableStateOf(Rect.Zero) }
    var dragging by remember { mutableIntStateOf(-1) }
    val primary = MaterialTheme.colorScheme.primary

    fun toScreen(c: Offset) = Offset(imageRect.left + c.x * imageRect.width, imageRect.top + c.y * imageRect.height)

    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val grab = 48.dp.toPx()
                detectDragGestures(
                    onDragStart = { pos ->
                        dragging = corners.indices.minByOrNull { (toScreen(corners[it]) - pos).getDistance() }
                            ?.takeIf { (toScreen(corners[it]) - pos).getDistance() < grab * 1.5f } ?: -1
                    },
                    onDragEnd = { dragging = -1 },
                    onDragCancel = { dragging = -1 },
                    onDrag = { change, amount ->
                        val i = dragging
                        if (i >= 0 && imageRect.width > 0) {
                            change.consume()
                            val c = corners[i]
                            corners[i] = Offset(
                                (c.x + amount.x / imageRect.width).coerceIn(0f, 1f),
                                (c.y + amount.y / imageRect.height).coerceIn(0f, 1f),
                            )
                        }
                    },
                )
            },
    ) {
        // Image centrée avec une marge pour pouvoir attraper les coins au bord
        val margin = 28.dp.toPx()
        val scale = min((size.width - 2 * margin) / image.width, (size.height - 2 * margin) / image.height)
        val w = image.width * scale
        val h = image.height * scale
        val left = (size.width - w) / 2
        val top = (size.height - h) / 2
        imageRect = Rect(left, top, left + w, top + h)

        drawImage(
            image,
            dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
        )

        val pts = corners.map { toScreen(it) }
        val quad = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            pts.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        // Assombrit ce qui sera coupé
        val shade = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(imageRect)
            addPath(quad)
        }
        drawPath(shade, Color.Black.copy(alpha = 0.5f))
        drawPath(quad, primary, style = Stroke(width = 3.dp.toPx()))
        pts.forEachIndexed { i, p ->
            drawCircle(Color.White, radius = 14.dp.toPx(), center = p)
            drawCircle(primary, radius = if (i == dragging) 12.dp.toPx() else 10.dp.toPx(), center = p)
        }
        if (dragging >= 0) {
            // Loupe : agrandit la zone sous le doigt pour placer le coin précisément
            val p = pts[dragging]
            val src = corners[dragging]
            val zoomSize = Size(110.dp.toPx(), 110.dp.toPx())
            val zoomCenter = if (p.y > size.height / 2) Offset(p.x, p.y - 150.dp.toPx()) else Offset(p.x, p.y + 150.dp.toPx())
            val srcHalf = 40
            val sx = (src.x * image.width).roundToInt().coerceIn(srcHalf, image.width - srcHalf)
            val sy = (src.y * image.height).roundToInt().coerceIn(srcHalf, image.height - srcHalf)
            val zoomTopLeft = Offset(
                (zoomCenter.x - zoomSize.width / 2).coerceIn(0f, size.width - zoomSize.width),
                (zoomCenter.y - zoomSize.height / 2).coerceIn(0f, size.height - zoomSize.height),
            )
            drawImage(
                image,
                srcOffset = IntOffset(sx - srcHalf, sy - srcHalf),
                srcSize = IntSize(srcHalf * 2, srcHalf * 2),
                dstOffset = IntOffset(zoomTopLeft.x.roundToInt(), zoomTopLeft.y.roundToInt()),
                dstSize = IntSize(zoomSize.width.roundToInt(), zoomSize.height.roundToInt()),
            )
            drawRect(primary, topLeft = zoomTopLeft, size = zoomSize, style = Stroke(width = 2.dp.toPx()))
            val c = zoomTopLeft + Offset(zoomSize.width / 2, zoomSize.height / 2)
            drawLine(primary, c - Offset(12f, 0f), c + Offset(12f, 0f), strokeWidth = 2f)
            drawLine(primary, c - Offset(0f, 12f), c + Offset(0f, 12f), strokeWidth = 2f)
        }
    }
}
