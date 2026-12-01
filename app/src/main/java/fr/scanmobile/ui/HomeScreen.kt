package fr.scanmobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import fr.scanmobile.data.OutboxItem
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    var confirmDiscard by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showUpdate by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ScanMobile", fontWeight = FontWeight.SemiBold) },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Importer un PDF ou des photos") },
                                onClick = { menuOpen = false; vm.pickImport() },
                            )
                            DropdownMenuItem(
                                text = { Text("Scanner Google") },
                                onClick = { menuOpen = false; vm.scanWithGoogle() },
                            )
                            DropdownMenuItem(
                                text = { Text("Mise à jour (version ${vm.appVersion})") },
                                onClick = { menuOpen = false; showUpdate = true },
                            )
                        }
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
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                if (vm.pages.isNotEmpty()) {
                    DraftCard(vm, onDiscard = { confirmDiscard = true })
                    TextButton(onClick = { vm.pickImport() }) { Text("Importer un PDF ou des photos dans ce brouillon") }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        OutlinedButton(
                            onClick = { vm.pickImport() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Importer un PDF ou des photos")
                        }
                        Text(
                            "Astuce : pose la feuille sur un fond sombre (table, classeur) pour que le contour soit bien détecté.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }

            item {
                Text(
                    "Derniers PDF",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            if (vm.history.isEmpty()) {
                item {
                    Text(
                        "Tes PDF apparaîtront ici. Touche-en un pour le voir, le modifier ou le renvoyer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(vm.history, key = { it.id }) { item ->
                HistoryCard(
                    item = item,
                    onOpen = { vm.goTo(Screen.Preview(item.id)) },
                    onSend = { vm.resend(item, useLastTarget = true) },
                    sendLabel = vm.lastTarget?.appLabel,
                )
            }
        }
    }

    if (showUpdate) {
        AlertDialog(
            onDismissRequest = { showUpdate = false },
            title = { Text("Mise à jour") },
            text = {
                Text(
                    "Version installée : ${vm.appVersion}\n\n" +
                        "Télécharge la dernière version sur GitHub et installe-la par-dessus celle-ci : " +
                        "tes PDF, ton brouillon et tes réglages sont conservés.\n\n" +
                        "Ne désinstalle pas l'appli avant : ça effacerait tout.",
                )
            },
            confirmButton = {
                TextButton(onClick = { showUpdate = false; vm.openReleasesPage() }) { Text("Ouvrir la page de téléchargement") }
            },
            dismissButton = { TextButton(onClick = { showUpdate = false }) { Text("Fermer") } },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Jeter le brouillon ?") },
            text = { Text("Les ${vm.pages.size} pages du brouillon seront supprimées.") },
            confirmButton = {
                TextButton(onClick = { vm.discardDraft(); confirmDiscard = false }) { Text("Jeter") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun DraftCard(vm: MainViewModel, onDiscard: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val editing = vm.editingItem
            Text(
                if (editing != null) "Modification de « ${editing.name} »" else "Brouillon en cours",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(vm.pages.take(12), key = { it.id }) { page ->
                    AsyncImage(
                        model = vm.pageFile(page),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 48.dp, height = 68.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.goTo(Screen.Editor) }) { Text("Continuer") }
                OutlinedButton(onClick = onDiscard) { Text("Jeter") }
                Spacer(Modifier.weight(1f))
                Text("${vm.pages.size} p.", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun HistoryCard(item: OutboxItem, onOpen: () -> Unit, onSend: () -> Unit, sendLabel: String?) {
    val date = remember(item.createdAt) {
        SimpleDateFormat("dd/MM à HH:mm", Locale.FRANCE).format(Date(item.createdAt))
    }
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 56.dp, height = 79.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White)
                    .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(6.dp)),
            ) {
                if (item.thumbPath != null) {
                    AsyncImage(
                        model = File(item.thumbPath),
                        contentDescription = "Aperçu",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${item.pageCount} page${if (item.pageCount > 1) "s" else ""} · ${MainViewModel.formatSize(item.sizeBytes)} · $date",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.wasSent) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (item.sharedWith != null) "Envoyé via ${item.sharedWith}" else "Envoyé",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        "Pas encore envoyé",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            IconButton(onClick = onSend) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = if (sendLabel != null) "Envoyer via $sendLabel" else "Envoyer",
                )
            }
        }
    }
}
