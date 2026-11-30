package fr.scanmobile.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import fr.scanmobile.imaging.PdfPages
import fr.scanmobile.share.ShareTarget
import fr.scanmobile.share.ShareTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Aperçu d'un PDF de l'historique : toutes ses pages, avec Modifier / Envoyer / Supprimer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(vm: MainViewModel, snackbar: SnackbarHostState, itemId: String) {
    val item = vm.history.firstOrNull { it.id == itemId }
    if (item == null) {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
                title = {
                    Column {
                        Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${item.pageCount} page${if (item.pageCount > 1) "s" else ""} · ${MainViewModel.formatSize(item.sizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Supprimer du téléphone")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = { vm.editItem(item) }, modifier = Modifier.height(52.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Modifier")
                    }
                    SendButton(
                        target = vm.lastTarget,
                        modifier = Modifier.weight(1f),
                        onClick = { vm.resend(item, useLastTarget = true) },
                    )
                    if (vm.lastTarget != null) {
                        IconButton(onClick = { vm.resend(item, useLastTarget = false) }) {
                            Icon(Icons.Default.Share, contentDescription = "Autre application")
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PdfPagesList(vm.pdfFile(item), Modifier.padding(padding))
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer « ${item.name} » ?") },
            text = { Text("Le PDF sera supprimé du téléphone. Les copies déjà envoyées sur le PC ne sont pas touchées.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteItem(item) }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
        )
    }
}

/** Les pages d'un PDF, dessinées à la demande pendant le défilement. */
@Composable
private fun PdfPagesList(file: File, modifier: Modifier = Modifier) {
    val doc = remember(file) { runCatching { PdfPages(file) }.getOrNull() }
    DisposableEffect(doc) { onDispose { doc?.close() } }
    if (doc == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Aperçu indisponible") }
        return
    }
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(doc.pageCount) { i ->
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
                val bmp by produceState<Bitmap?>(null, i, widthPx) {
                    value = withContext(Dispatchers.IO) { runCatching { doc.render(i, widthPx) }.getOrNull() }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(doc.aspectRatios[i])
                        .shadow(2.dp)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    val b = bmp
                    if (b != null) {
                        Image(b.asImageBitmap(), "Page ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else {
                        CircularProgressIndicator(Modifier.size(28.dp))
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                    ) {
                        Text(
                            "${i + 1} / ${doc.pageCount}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Bouton d'envoi : montre l'icône et le nom de l'appli utilisée la dernière fois
 * (ex. « Envoyer vers l'ordinateur — Lien avec Windows »), sinon « Envoyer… ».
 */
@Composable
fun SendButton(
    target: ShareTarget?,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val icon = remember(target?.component) {
        target?.let { ShareTargets.icon(context, it.component)?.toBitmap(96, 96)?.asImageBitmap() }
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(if (big) 68.dp else 52.dp),
        shape = MaterialTheme.shapes.large,
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(if (big) 32.dp else 24.dp))
        } else {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                when {
                    target == null -> "Envoyer…"
                    big -> target.label
                    else -> "Envoyer"
                },
                style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (big && target != null && target.appLabel != target.label) {
                Text(target.appLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}
