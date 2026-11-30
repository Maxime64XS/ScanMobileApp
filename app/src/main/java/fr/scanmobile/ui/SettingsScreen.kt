package fr.scanmobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import fr.scanmobile.data.SmbSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    val initial = vm.smb
    var host by rememberSaveable { mutableStateOf(initial.host) }
    var share by rememberSaveable { mutableStateOf(initial.share) }
    var folder by rememberSaveable { mutableStateOf(initial.folder) }
    var user by rememberSaveable { mutableStateOf(initial.user) }
    var password by remember { mutableStateOf(initial.password) }
    var domain by rememberSaveable { mutableStateOf(initial.domain) }
    var showPassword by remember { mutableStateOf(false) }

    fun current() = SmbSettings(host.trim(), share.trim(), folder.trim(), user.trim(), password, domain.trim())

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
                title = { Text("Réglages du PC") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Le PDF est copié directement dans un dossier partagé de ton PC Windows, sur le Wi-Fi de la maison. " +
                    "Le guide pas à pas est dans le README du projet.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = host, onValueChange = { host = it },
                label = { Text("Adresse IP du PC") },
                placeholder = { Text("ex. 192.168.1.20") },
                supportingText = { Text("Sur le PC : touche Windows → « cmd » → ipconfig → « Adresse IPv4 »") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = share, onValueChange = { share = it },
                label = { Text("Nom du partage") },
                placeholder = { Text("ex. Scans") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = folder, onValueChange = { folder = it },
                label = { Text("Dossier dans le partage (facultatif)") },
                placeholder = { Text("vide = racine du partage") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = user, onValueChange = { user = it },
                label = { Text("Utilisateur Windows") },
                placeholder = { Text("ex. adresse du compte Microsoft") },
                supportingText = { Text("Compte Microsoft : son adresse e-mail. Compte local : son nom.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                label = { Text("Mot de passe Windows") },
                supportingText = { Text("Le vrai mot de passe du compte, pas le code PIN. Stocké chiffré sur le téléphone.") },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Cacher" else "Voir") }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = domain, onValueChange = { domain = it },
                label = { Text("Domaine (facultatif, laisser vide en général)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { vm.testSettings(current()) }, enabled = current().isComplete) {
                    Text("Tester")
                }
                Button(onClick = {
                    vm.saveSettings(current())
                    vm.notify("Réglages enregistrés")
                    vm.back()
                }) { Text("Enregistrer") }
            }

            vm.settingsTestResult?.let { (ok, text) ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Warning, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("$text")
                    }
                }
            }
        }
    }
}
