package dz.llmrouter.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dz.llmrouter.agent.GitHubPublisher
import dz.llmrouter.agent.LocalWorkspace
import dz.llmrouter.agent.ProjectConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GitHubPublishDialog(
    config: ProjectConfig,
    ws: LocalWorkspace,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    var token by remember { mutableStateOf(config.githubToken) }
    var user by remember { mutableStateOf(config.githubUser) }
    var repo by remember { mutableStateOf(config.githubRepo.ifBlank { config.projectName.lowercase().replace(Regex("[^a-z0-9-]"), "-") }) }
    var message by remember { mutableStateOf("Initial commit from FazilBnLLMAPI") }
    var isPrivate by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var resultUrl by remember { mutableStateOf("") }
    var verified by remember { mutableStateOf(config.githubUser.isNotBlank()) }

    fun fileCount(): Int = ws.root.walkTopDown().count {
        it.isFile && !it.relativeTo(ws.root).path.startsWith(".snapshots") && !it.relativeTo(ws.root).path.startsWith("imports")
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Publier sur GitHub", fontWeight = FontWeight.Bold, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!verified) {
                    Text("Token GitHub (scope repo)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Créer un token : github.com/settings/tokens",
                        color = Color(0xFF2563EB),
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { uriHandler.openUri("https://github.com/settings/tokens/new?scopes=repo") }
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        placeholder = { Text("ghp_...") },
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        enabled = token.isNotBlank() && !busy,
                        onClick = {
                            busy = true
                            status = "Vérification du token..."
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    GitHubPublisher(token.trim()).getCurrentUser()
                                }
                                busy = false
                                res.onSuccess {
                                    user = it
                                    verified = true
                                    config.githubToken = token.trim()
                                    config.githubUser = it
                                    status = "Connecté : $it"
                                }
                                res.onFailure {
                                    status = "Token invalide : ${it.message?.take(80)}"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text(if (busy) "Vérification…" else "Vérifier le token") }
                } else {
                    Text("Connecté : $user", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color(0xFF2E7D32))
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = repo,
                        onValueChange = { repo = it },
                        label = { Text("Nom du dépôt", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = { Text("Message de commit", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = isPrivate, onCheckedChange = { isPrivate = it })
                        Spacer(Modifier.width(8.dp))
                        Text("Dépôt privé", fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Fichiers à publier : ${fileCount()} (excl. .snapshots et imports)",
                        fontSize = 11.sp, color = Color(0xFF6F6B63)
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        enabled = repo.isNotBlank() && !busy,
                        onClick = {
                            busy = true
                            status = "Publication en cours..."
                            resultUrl = ""
                            scope.launch {
                                val files = withContext(Dispatchers.IO) {
                                    val map = mutableMapOf<String, String>()
                                    ws.root.walkTopDown().forEach { f ->
                                        if (f.isFile) {
                                            val rel = f.relativeTo(ws.root).path
                                            if (!rel.startsWith(".snapshots") && !rel.startsWith("imports") && f.length() < 1_000_000) {
                                                try { map[rel] = f.readText(Charsets.UTF_8) } catch (_: Exception) {}
                                            }
                                        }
                                    }
                                    map
                                }
                                val res = withContext(Dispatchers.IO) {
                                    GitHubPublisher(token.trim()).publishFiles(
                                        user = user,
                                        repo = repo.trim(),
                                        files = files,
                                        message = message.trim().ifBlank { "Update from FazilBnLLMAPI" },
                                        isPrivate = isPrivate
                                    )
                                }
                                busy = false
                                res.onSuccess {
                                    resultUrl = it
                                    status = "Publié ✅"
                                    config.githubRepo = repo.trim()
                                }
                                res.onFailure {
                                    status = "Échec : ${it.message?.take(150)}"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                    ) { Text(if (busy) "Publication…" else "Publier sur GitHub") }
                }
                if (status.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(status, fontSize = 12.sp, color = Color(0xFF4B5563))
                }
                if (resultUrl.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        resultUrl,
                        color = Color(0xFF2563EB),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.clickable { uriHandler.openUri(resultUrl) }
                    )
                }
            }
        },
        confirmButton = {
            if (verified) {
                TextButton(onClick = {
                    config.githubToken = ""
                    config.githubUser = ""
                    token = ""; user = ""; verified = false
                    status = ""
                }) { Text("Déconnecter", color = Color(0xFFDC2626)) }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (!busy) onDismiss() }) { Text("Fermer") }
        }
    )
}
