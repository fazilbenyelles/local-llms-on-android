package dz.llmrouter.ui

import com.example.local_llm.LanServerStateStore
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dz.llmrouter.agent.LocalRoutingMode
import dz.llmrouter.agent.ProjectConfig
import dz.llmrouter.net.LocalServerClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LocalSettingsScreen(projectConfig: ProjectConfig, onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val localClient = remember(projectConfig) { LocalServerClient(projectConfig) }
    var host by remember { mutableStateOf(projectConfig.localHost) }
    var port by remember { mutableStateOf(projectConfig.localPort.toString()) }
    var password by remember { mutableStateOf(projectConfig.localPassword) }
    var apiToken by remember { mutableStateOf(projectConfig.localApiToken) }
    var result by remember { mutableStateOf("") }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var loading by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) {
                androidx.compose.material3.Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                Text(" Retour")
            }
            Text("Local (Pocket LLM)", style = MaterialTheme.typography.titleLarge)
        }
        Text("Connexion au serveur Pocket LLM sur ce téléphone. L'adresse par défaut 127.0.0.1 évite le réseau local.")
        OutlinedTextField(
            value = host,
            onValueChange = {
                host = it
                if (it.matches(Regex("[A-Za-z0-9.-]{1,253}"))) projectConfig.localHost = it
            },
            label = { Text("Hôte") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = port,
            onValueChange = {
                port = it.filter(Char::isDigit).take(5)
                port.toIntOrNull()?.takeIf { value -> value in 1..65535 }?.let { value -> projectConfig.localPort = value }
            },
            label = { Text("Port") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; projectConfig.localPassword = it },
            label = { Text("Mot de passe LAN Pocket LLM") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Routage", style = MaterialTheme.typography.titleMedium)
        LocalRoutingMode.entries.forEach { mode ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = projectConfig.localRoutingMode == mode,
                    onClick = { projectConfig.localRoutingMode = mode }
                )
                Text(mode.title)
            }
        }
        Text("Hors-ligne uniquement n'utilise que 127.0.0.1. Les modèles cloud restent désactivés dans ce mode.")

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !loading,
                onClick = {
                    loading = true
                    scope.launch {
                        val ping = withContext(Dispatchers.IO) { localClient.ping() }
                        result = ping.fold(
                            onSuccess = { "Serveur disponible. Modèles : $it" },
                            onFailure = { "Connexion impossible : ${it.message}" }
                        )
                        loading = false
                    }
                }
            ) {
                if (loading) CircularProgressIndicator() else Text("Tester")
            }
            Button(
                enabled = !loading,
                onClick = {
                    loading = true
                    scope.launch {
                        val listed = withContext(Dispatchers.IO) { localClient.listModels() }
                        models = listed.getOrElse { emptyList() }
                        result = listed.fold(
                            onSuccess = { "Modèles : ${it.joinToString().ifBlank { "aucun" }}" },
                            onFailure = { "Impossible de lister les modèles : ${it.message}" }
                        )
                        loading = false
                    }
                }
            ) { Text("Lister les modèles") }
        }
        if (models.isNotEmpty()) Text(models.joinToString("\n"))
        if (result.isNotBlank()) Text(result)

        Button(
            onClick = {
                val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                if (launch == null) Toast.makeText(context, "Pocket LLM est introuvable.", Toast.LENGTH_SHORT).show()
                else context.startActivity(launch)
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Ouvrir Pocket LLM") }
        TextButton(onClick = {
            val savedEndpoint = LanServerStateStore.read(context).endpoint
                ?.removeSuffix("/ui")
                ?.let { "$it/v1" }
            clipboard.setText(AnnotatedString(savedEndpoint ?: "http://$host:$port/v1"))
            Toast.makeText(context, "URL copiée.", Toast.LENGTH_SHORT).show()
        }) {
            androidx.compose.material3.Icon(Icons.Default.ContentCopy, contentDescription = null)
            Text(" Copier l'URL LAN")
        }
        Spacer(Modifier.height(4.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Serveur API Agent Studio (localhost uniquement)", style = MaterialTheme.typography.titleSmall)
                Text("http://127.0.0.1:3001/v1")
                OutlinedTextField(
                    value = apiToken,
                    onValueChange = {},
                    label = { Text("Jeton Bearer") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(apiToken))
                    Toast.makeText(context, "Jeton API copié.", Toast.LENGTH_SHORT).show()
                }) {
                    androidx.compose.material3.Icon(Icons.Default.ContentCopy, contentDescription = null)
                    Text(" Copier le jeton")
                }
            }
        }
    }
}
