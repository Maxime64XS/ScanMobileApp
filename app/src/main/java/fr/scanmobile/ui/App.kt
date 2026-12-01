package fr.scanmobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun App(vm: MainViewModel, onExit: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.messages.collect { msg ->
            // Un nouveau message remplace tout de suite le précédent (pas de file d'attente)
            snackbar.currentSnackbarData?.dismiss()
            launch {
                val result = snackbar.showSnackbar(
                    message = msg.text,
                    actionLabel = msg.actionLabel,
                    withDismissAction = msg.actionLabel == null,
                    duration = if (msg.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                if (result == SnackbarResult.ActionPerformed) msg.action?.invoke()
            }
        }
    }

    // Un « Annuler » de l'éditeur n'a plus de sens une fois sorti de l'éditeur
    LaunchedEffect(vm.screen) {
        val s = vm.screen
        if (s == Screen.Home || s == Screen.Export || s is Screen.Preview) snackbar.currentSnackbarData?.dismiss()
    }

    BackHandler(enabled = vm.screen != Screen.Home) {
        if (!vm.back()) onExit()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (val s = vm.screen) {
            Screen.Home -> HomeScreen(vm, snackbar)
            Screen.Editor -> EditorScreen(vm, snackbar)
            is Screen.PageView -> PageViewScreen(vm, snackbar, s.index)
            is Screen.Crop -> CropScreen(vm, s.pageId)
            Screen.Export -> ExportScreen(vm, snackbar)
            is Screen.Preview -> PreviewScreen(vm, snackbar, s.itemId)
            Screen.Camera -> CameraScreen(vm, snackbar)
        }

        vm.confirmEdit?.let { item ->
            AlertDialog(
                onDismissRequest = { vm.cancelEdit() },
                title = { Text("Remplacer le brouillon ?") },
                text = { Text("Un brouillon de ${vm.pages.size} pages est en cours. Il sera jeté pour ouvrir « ${item.name} ».") },
                confirmButton = { TextButton(onClick = { vm.editItem(item, force = true) }) { Text("Ouvrir quand même") } },
                dismissButton = { TextButton(onClick = { vm.cancelEdit() }) { Text("Annuler") } },
            )
        }

        vm.busy?.let { label ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    // Bloque les appuis pendant l'opération
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                contentAlignment = Alignment.Center,
            ) {
                Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
                    Column(
                        Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(label)
                    }
                }
            }
        }
    }
}
