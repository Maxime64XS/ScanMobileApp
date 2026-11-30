package fr.scanmobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import fr.scanmobile.data.QualityMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    val preparing = vm.preparing
    val working = preparing != null
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val target = vm.lastTarget
    val canSend = !working && vm.exportName.isNotBlank()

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
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            OutlinedTextField(
                value = vm.exportName,
                onValueChange = { vm.updateName(it) },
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

            vm.editingItem?.let { editing ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(
                        "Cette version remplacera « ${editing.name} » dans tes derniers PDF.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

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
                    "PDF de ${MainViewModel.formatSize(est.bytes + 2000)}"
                } else {
                    "Calcul de la taille… ${est.done}/${est.total}"
                }
                Text(
                    "${vm.mode.description} · $estText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (preparing != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Création du PDF… ${preparing.first}/${preparing.second}")
                    LinearProgressIndicator(
                        progress = { if (preparing.second > 0) preparing.first.toFloat() / preparing.second else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SendButton(
                    target = target,
                    big = true,
                    enabled = canSend,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        keyboard?.hide()
                        vm.send(useLastTarget = true)
                    },
                )
                if (target != null) {
                    OutlinedButton(
                        onClick = {
                            keyboard?.hide()
                            vm.send(useLastTarget = false)
                        },
                        enabled = canSend,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Autre application…")
                    }
                } else {
                    Text(
                        "Choisis « Lien avec Windows » dans la liste : l'appli s'en souviendra, " +
                            "et la prochaine fois l'envoi se fera en un appui.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
