package fr.scanmobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.scanmobile.data.OutboxItem
import fr.scanmobile.data.SendStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    var confirmDiscard by remember { mutableStateOf(false) }
    var showError by remember { mutableStateOf<OutboxItem?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ScanMobile") },
                actions = {
                    IconButton(onClick = { vm.goTo(Screen.Settings) }) {
                        Icon(Icons.Default.Settings, contentDescription = "Réglages")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!vm.smb.isComplete) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Configure ton PC", style = MaterialTheme.typography.titleMedium)
                            Text("Indique l'adresse du PC et le dossier partagé pour pouvoir envoyer les PDF en un appui.")
                            FilledTonalButton(onClick = { vm.goTo(Screen.Settings) }) { Text("Ouvrir les réglages") }
                        }
                    }
                }
            }

            item {
                if (vm.pages.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Brouillon en cours", style = MaterialTheme.typography.titleMedium)
                            Text("${vm.pages.size} page${if (vm.pages.size > 1) "s" else ""} pas encore envoyée${if (vm.pages.size > 1) "s" else ""}")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.goTo(Screen.Editor) }) { Text("Continuer") }
                                OutlinedButton(onClick = { confirmDiscard = true }) { Text("Jeter") }
                            }
                        }
                    }
                } else {
                    Button(
                        onClick = { vm.scanNew() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                    ) {
                        Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(16.dp))
                        Text("Scanner des feuilles", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }

            if (vm.history.isNotEmpty()) {
                item {
                    Text(
                        "Derniers PDF",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                items(vm.history, key = { it.id }) { item ->
                    HistoryRow(
                        item = item,
                        onResend = { vm.resend(item) },
                        onShare = { vm.share(item) },
                        onDelete = { vm.deleteItem(item) },
                        onShowError = { showError = item },
                    )
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Jeter le brouillon ?") },
            text = { Text("Les ${vm.pages.size} pages scannées seront supprimées.") },
            confirmButton = {
                TextButton(onClick = { vm.discardDraft(); confirmDiscard = false }) { Text("Jeter") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Annuler") } },
        )
    }

    showError?.let { item ->
        AlertDialog(
            onDismissRequest = { showError = null },
            title = { Text("Échec de l'envoi") },
            text = { Text(item.error ?: "Erreur inconnue") },
            confirmButton = {
                TextButton(onClick = { showError = null; vm.resend(item) }) { Text("Réessayer") }
            },
            dismissButton = { TextButton(onClick = { showError = null }) { Text("Fermer") } },
        )
    }
}

@Composable
private fun HistoryRow(
    item: OutboxItem,
    onResend: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onShowError: () -> Unit,
) {
    val date = remember(item.createdAt) {
        SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date(item.createdAt))
    }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val where = if (item.folder.isNotEmpty()) "${item.folder} · " else ""
                Text(
                    "$where${item.pageCount} p. · ${MainViewModel.formatSize(item.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when (item.status) {
                    SendStatus.SENT -> StatusLine(Icons.Default.CheckCircle, "Envoyé au PC · $date", MaterialTheme.colorScheme.primary)
                    SendStatus.FAILED -> TextButton(onClick = onShowError, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        StatusLine(Icons.Default.Warning, "Échec · voir pourquoi", MaterialTheme.colorScheme.error)
                    }
                    SendStatus.SHARED -> StatusLine(Icons.Default.Share, "Partagé · $date", MaterialTheme.colorScheme.secondary)
                    SendStatus.PENDING -> StatusLine(Icons.Default.Refresh, "Pas encore envoyé · $date", MaterialTheme.colorScheme.secondary)
                }
            }
            IconButton(onClick = onResend) { Icon(Icons.Default.Refresh, contentDescription = "Renvoyer au PC") }
            IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Partager") }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Supprimer du téléphone") }
        }
    }
}

@Composable
private fun StatusLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, color = color, style = MaterialTheme.typography.labelMedium)
    }
}
