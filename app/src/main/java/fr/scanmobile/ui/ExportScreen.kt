package fr.scanmobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import fr.scanmobile.data.QualityMode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    val state = vm.sendState
    val working = state is SendState.Preparing || state is SendState.Uploading
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        if (vm.exportName.isEmpty()) focus.requestFocus()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.back() }, enabled = !working) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour aux pages")
                    }
                },
                title = { Text("Envoyer ${vm.pages.size} page${if (vm.pages.size > 1) "s" else ""}") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = vm.exportName,
                onValueChange = { vm.exportName = it },
                label = { Text("Nom du PDF") },
                placeholder = { Text("ex. Maths - TD3 suites") },
                singleLine = true,
                enabled = !working,
                suffix = { Text(".pdf") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )

            // ----- Rangement -----
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = vm.exportFolder,
                    onValueChange = { vm.exportFolder = it },
                    label = { Text("Sous-dossier (facultatif)") },
                    placeholder = { Text("vide = dossier principal") },
                    leadingIcon = { Icon(AppIcons.Folder, contentDescription = null) },
                    singleLine = true,
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth(),
                )
                val choices = remember(vm.remoteFolders, vm.recentFolders) {
                    (vm.recentFolders + vm.remoteFolders).distinctBy { it.lowercase() }
                }
                if (choices.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = vm.exportFolder.isBlank(),
                            onClick = { vm.exportFolder = "" },
                            label = { Text("Dossier principal") },
                            enabled = !working,
                        )
                        choices.forEach { f ->
                            FilterChip(
                                selected = MainViewModel.cleanFolder(vm.exportFolder).equals(f, ignoreCase = true),
                                onClick = { vm.exportFolder = f },
                                label = { Text(f) },
                                enabled = !working,
                            )
                        }
                    }
                }
                val target = buildString {
                    append("\\\\${vm.smb.host}\\${vm.smb.share}")
                    MainViewModel.cleanFolder(vm.smb.folder).takeIf { it.isNotEmpty() }?.let { append("\\$it") }
                    MainViewModel.cleanFolder(vm.exportFolder).takeIf { it.isNotEmpty() }?.let { append("\\$it") }
                    append("\\${MainViewModel.cleanName(vm.exportName).ifEmpty { "…" }}.pdf")
                }
                if (vm.smb.isComplete) {
                    Text(
                        "→ $target",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ----- Compression -----
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Compression", style = MaterialTheme.typography.titleSmall)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    QualityMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = vm.mode == m,
                            onClick = { vm.selectMode(m) },
                            shape = SegmentedButtonDefaults.itemShape(i, QualityMode.entries.size),
                            enabled = !working,
                        ) { Text(m.label) }
                    }
                }
                val est = vm.estimate
                val estText = if (est.complete) {
                    "Taille du PDF : ${MainViewModel.formatSize(est.bytes + 2000)}"
                } else {
                    "Calcul de la taille… ${est.done}/${est.total}"
                }
                Text(
                    "${vm.mode.description} · $estText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ----- Envoi -----
            when (state) {
                is SendState.Preparing -> Progress(
                    "Préparation des pages ${state.done}/${state.total}…",
                    if (state.total > 0) state.done.toFloat() / state.total else 0f,
                )
                is SendState.Uploading -> Progress(
                    "Envoi au PC… ${MainViewModel.formatSize(state.sent)} / ${MainViewModel.formatSize(state.total)}",
                    if (state.total > 0) state.sent.toFloat() / state.total else 0f,
                )
                is SendState.Failed -> Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Envoi impossible", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(state.message)
                        Text("Le PDF est créé et gardé sur le téléphone.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.retrySend() }) { Text("Réessayer") }
                            OutlinedButton(onClick = { vm.keepForLater() }) { Text("Plus tard") }
                        }
                    }
                }
                SendState.Idle -> Unit
            }

            if (state !is SendState.Failed) {
                Button(
                    onClick = {
                        keyboard?.hide()
                        vm.send()
                    },
                    enabled = !working && vm.exportName.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Envoyer au PC", style = MaterialTheme.typography.titleMedium)
                }
                OutlinedButton(
                    onClick = {
                        keyboard?.hide()
                        vm.send(shareInstead = true)
                    },
                    enabled = !working && vm.exportName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Share, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Partager ailleurs (mail, Drive…)")
                }
                if (!vm.smb.isComplete) {
                    Text(
                        "Le PC n'est pas encore configuré : va dans Réglages depuis l'accueil.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun Progress(label: String, fraction: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label)
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
}
