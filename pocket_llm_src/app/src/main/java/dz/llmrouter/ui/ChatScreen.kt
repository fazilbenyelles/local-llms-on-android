package dz.llmrouter.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dz.llmrouter.data.AiModel
import dz.llmrouter.data.DefaultModels
import dz.llmrouter.data.DefaultProviders
import dz.llmrouter.data.Provider
import dz.llmrouter.data.ProviderRepository
import dz.llmrouter.router.FailoverEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChatMsg(
    val role: String,
    val text: String,
    val meta: String? = null
)

private enum class AppScreen {
    CHAT,
    KEYS,
    PROVIDERS,
    PROVIDER_FORM,
    MODELS,
    SERVER_LOGS
}

@Composable
fun ChatScreen(repo: ProviderRepository, engine: FailoverEngine) {
    DzApp(repo = repo, engine = engine)
}

@Composable
fun DzApp(repo: ProviderRepository, engine: FailoverEngine) {
    var screen by remember { mutableStateOf(AppScreen.CHAT) }
    var selectedProvider by remember { mutableStateOf<Provider?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var selectedModelId by remember { mutableStateOf(repo.getSelectedModelId()) }
    var menuExpanded by remember { mutableStateOf(false) }

    val configuredCount = remember(refreshTick) { repo.listConfiguredKeyedProviders().size }

    when (screen) {
        AppScreen.CHAT -> {
            MainChatView(
                repo = repo,
                engine = engine,
                selectedModelId = selectedModelId,
                configuredCount = configuredCount,
                menuExpanded = menuExpanded,
                onMenuExpandedChange = { menuExpanded = it },
                onSelectModel = { id ->
                    selectedModelId = id
                    repo.setSelectedModelId(id)
                },
                onOpenModels = { screen = AppScreen.MODELS },
                onOpenKeys = { screen = AppScreen.KEYS },
                onOpenServerLogs = { screen = AppScreen.SERVER_LOGS }
            )
        }

        AppScreen.MODELS -> {
            ModelPickerScreen(
                repo = repo,
                engine = engine,
                selectedModelId = selectedModelId,
                onSelect = { id ->
                    selectedModelId = id
                    repo.setSelectedModelId(id)
                    screen = AppScreen.CHAT
                },
                onClose = { screen = AppScreen.CHAT }
            )
        }

        AppScreen.KEYS -> {
            KeysScreen(
                repo = repo,
                engine = engine,
                refreshTick = refreshTick,
                onRefresh = { refreshTick++ },
                onAddKey = { screen = AppScreen.PROVIDERS },
                onBack = { screen = AppScreen.CHAT }
            )
        }

        AppScreen.PROVIDERS -> {
            ProvidersListScreen(
                repo = repo,
                refreshTick = refreshTick,
                onSelectProvider = { p ->
                    selectedProvider = p
                    screen = AppScreen.PROVIDER_FORM
                },
                onClose = { screen = AppScreen.KEYS }
            )
        }

        AppScreen.PROVIDER_FORM -> {
            val p = selectedProvider
            if (p == null) {
                screen = AppScreen.PROVIDERS
            } else {
                ProviderKeyFormScreen(
                    provider = p,
                    repo = repo,
                    onSaved = {
                        refreshTick++
                        screen = AppScreen.KEYS
                    },
                    onBack = { screen = AppScreen.PROVIDERS }
                )
            }
        }

        AppScreen.SERVER_LOGS -> {
            ServerAndLogsScreen(
                repo = repo,
                engine = engine,
                refreshTick = refreshTick,
                configuredCount = configuredCount,
                onClearLogs = {
                    repo.clearLogs()
                    refreshTick++
                },
                onBack = { screen = AppScreen.CHAT }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainChatView(
    repo: ProviderRepository,
    engine: FailoverEngine,
    selectedModelId: String,
    configuredCount: Int,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onSelectModel: (String) -> Unit,
    onOpenModels: () -> Unit,
    onOpenKeys: () -> Unit,
    onOpenServerLogs: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf(listOf<ChatMsg>()) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val selectedLabel = remember(selectedModelId) {
        if (selectedModelId == "auto") "Auto"
        else {
            DefaultModels.find(selectedModelId)?.displayName
                ?: DefaultModels.parseDynamicId(selectedModelId)?.second
                ?: "Auto"
        }
    }

    fun sendMessage(text: String) {
        val q = text.trim()
        if (q.isEmpty() || loading) return
        input = ""
        messages = messages + ChatMsg("user", q)
        loading = true
        scope.launch {
            val history = messages.map { it.role to it.text }
            val res = withContext(Dispatchers.IO) {
                engine.ask(history, selectedModelId)
            }
            loading = false
            if (res.error != null) {
                messages = messages + ChatMsg(
                    role = "assistant",
                    text = "Erreur : ${res.error}",
                    meta = "Échec de bascule"
                )
            } else {
                messages = messages + ChatMsg(
                    role = "assistant",
                    text = res.answer,
                    meta = "${res.providerName} · ${res.modelName} · ${res.latencyMs} ms"
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onMenuExpandedChange(true) }) {
                Icon(Icons.Default.Menu, contentDescription = "Menu", tint = Color(0xFF111827))
            }
            Spacer(Modifier.width(4.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFFF3F4F6),
                modifier = Modifier.clickable { onOpenModels() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF10B981))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = selectedLabel,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 140.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }

        if (menuExpanded) {
            ModalBottomSheet(onDismissRequest = { onMenuExpandedChange(false) }) {
                Column(Modifier.padding(16.dp)) {
                    Text("FazilBnLLMAPI", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Spacer(Modifier.height(12.dp))
                    MenuRow("Discussion", "Chat avec routage automatique") {
                        onMenuExpandedChange(false)
                    }
                    MenuRow("Clés ($configuredCount)", "Google AI Studio, Groq, Pollinations, OVH, etc.") {
                        onMenuExpandedChange(false)
                        onOpenKeys()
                    }
                    MenuRow("Choisir un modèle", "${DefaultModels.list.size}+ modèles + synchronisation") {
                        onMenuExpandedChange(false)
                        onOpenModels()
                    }
                    MenuRow("Serveur API local & Journal", "127.0.0.1:3001 · 10.1B tokens/mois") {
                        onMenuExpandedChange(false)
                        onOpenServerLogs()
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }

        if (messages.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(18.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProviderLogoBox("O", 0xFF111827)
                    ProviderLogoBox("∞", 0xFF2563EB)
                    ProviderLogoBox("✦", 0xFF6366F1)
                    ProviderLogoBox("G", 0xFF4285F4)
                    ProviderLogoBox("M", 0xFFEA580C)
                }

                Spacer(Modifier.height(24.dp))

                Text(
                    text = "Qu'avez-vous en tête ?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 28.sp,
                    lineHeight = 34.sp,
                    color = Color(0xFF111827)
                )

                Spacer(Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Transparent,
                    modifier = Modifier.clickable { onOpenModels() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF10B981))
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${engine.getCatalogModels().size} modèles gratuits prêts  >",
                            fontSize = 14.sp,
                            color = Color(0xFF4B5563)
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    text = "Auto trouve le bon modèle pour votre question.",
                    fontSize = 14.sp,
                    color = Color(0xFF6B7280)
                )

                Spacer(Modifier.height(24.dp))

                SuggestionRow(Icons.Default.Edit, "Écrire un e-mail") {
                    input = "Écris un e-mail professionnel pour "
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))
                SuggestionRow(Icons.Default.Code, "Expliquez du code") {
                    input = "Explique ce code simplement : "
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))
                SuggestionRow(Icons.Default.Explore, "Planifier un week-end") {
                    input = "Planifie un week-end à Alger avec un budget raisonnable."
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))

                Spacer(Modifier.height(20.dp))

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFF3F4F6),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenKeys() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = Color(0xFF111827))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Clés API & offres gratuites anonymes",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Text(
                                "Pollinations, Kilo, Ovh, Aihorde fonctionnent sans clé.",
                                fontSize = 12.sp,
                                color = Color(0xFF6B7280)
                            )
                        }
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = Color(0xFF6B7280))
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Spacer(Modifier.height(4.dp)) }
                items(messages) { msg ->
                    val isUser = msg.role == "user"
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isUser) Color(0xFF4F46E5) else Color(0xFFF3F4F6)
                        ) {
                            Text(
                                text = msg.text,
                                color = if (isUser) Color.White else Color(0xFF111827),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                fontSize = 15.sp
                            )
                        }
                        if (!isUser && msg.meta != null) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = msg.meta,
                                fontSize = 11.sp,
                                color = Color(0xFF6B7280),
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    }
                }
                if (loading) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (selectedModelId == "auto") "Recherche du meilleur modèle disponible..."
                                else "Appel de $selectedLabel...",
                                fontSize = 13.sp,
                                color = Color(0xFF6B7280)
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color(0xFFF3F4F6),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    IconButton(
                        onClick = {
                            if (messages.isNotEmpty()) messages = emptyList()
                            else onOpenKeys()
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Nouveau", tint = Color(0xFF374151))
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("Message...", color = Color(0xFF6B7280)) },
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        )
                    )
                    IconButton(onClick = { sendMessage(input) }) {
                        Icon(Icons.Default.Mic, contentDescription = "Micro", tint = Color(0xFF374151))
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { sendMessage(input) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (input.isNotBlank()) Color(0xFF4F46E5) else Color(0xFFE5E7EB))
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Envoyer",
                    tint = if (input.isNotBlank()) Color.White else Color(0xFF9CA3AF)
                )
            }
        }
    }
}

@Composable
private fun KeysScreen(
    repo: ProviderRepository,
    engine: FailoverEngine,
    refreshTick: Int,
    onRefresh: () -> Unit,
    onAddKey: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    val configured = remember(refreshTick) {
        repo.listConfiguredKeyedProviders().mapNotNull { DefaultProviders.find(it) }
    }
    val keyless = remember { DefaultProviders.list.filter { !it.requiresKey } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.Menu, contentDescription = "Menu")
            }
            Text("Clés", fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.weight(1f))
            Button(
                onClick = onAddKey,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF111827),
                    contentColor = Color.White
                )
            ) {
                Text("+ Ajouter une clé", fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(repo.exportConfig()))
                    Toast.makeText(context, "Configuration copiée dans le presse-papiers", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Exporter")
            }
            OutlinedButton(
                onClick = {
                    importText = ""
                    showImportDialog = true
                },
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Importer")
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(Modifier.weight(1f)) {
            items(configured) { p ->
                val label = repo.getLabel(p.id)?.takeIf { it.isNotBlank() } ?: "${p.name} key"
                val key = repo.getKey(p.id)
                val masked = repo.maskKey(key)
                val status = repo.getTestStatus(p.id)
                val tested = repo.getTestedAt(p.id)
                val enabled = repo.isProviderEnabled(p.id)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(p.badge, color = Color(p.color), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            if (status.isNotBlank()) {
                                Text(
                                    text = status,
                                    color = if (status == "SAINE") Color(0xFF10B981) else Color(0xFFDC2626),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Text(
                            "${p.id} · $masked" + if (tested.isNotBlank()) " · testée $tested" else "",
                            fontSize = 13.sp,
                            color = Color(0xFF6B7280)
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { engine.testProvider(p.id) }
                                    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                                    repo.setTestResult(p.id, res.isSuccess, time)
                                    onRefresh()
                                }
                            }) {
                                Text("Tester", color = Color(0xFF10B981))
                            }
                            TextButton(onClick = {
                                repo.removeKey(p.id)
                                onRefresh()
                            }) {
                                Text("Supprimer", color = Color(0xFFDC2626))
                            }
                            Spacer(Modifier.weight(1f))
                            Switch(
                                checked = enabled,
                                onCheckedChange = {
                                    repo.setProviderEnabled(p.id, it)
                                    onRefresh()
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = Color(0xFF10B981)
                                )
                            )
                        }
                    }
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))
            }

            item {
                Spacer(Modifier.height(14.dp))
                Text(
                    "TOUJOURS DISPONIBLE (SANS CLÉ)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF6B7280)
                )
                Spacer(Modifier.height(6.dp))
            }

            items(keyless) { p ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(p.badge, color = Color(p.color), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(p.name, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text(
                        "OFFRE GRATUITE ANONYME",
                        color = Color(0xFF10B981),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Importer la configuration") },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    placeholder = { Text("Collez ici le JSON exporté") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 8
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = repo.importConfig(importText)
                    Toast.makeText(
                        context,
                        if (ok) "Configuration importée" else "JSON invalide",
                        Toast.LENGTH_SHORT
                    ).show()
                    showImportDialog = false
                    if (ok) onRefresh()
                }) { Text("Importer") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Annuler") }
            }
        )
    }
}

@Composable
private fun ProviderLogoBox(letter: String, color: Long) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
        modifier = Modifier.size(50.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = letter,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                color = Color(color)
            )
        }
    }
}

@Composable
private fun SuggestionRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFF374151), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            fontSize = 16.sp,
            color = Color(0xFF111827)
        )
        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = Color(0xFF6B7280))
    }
}

@Composable
private fun MenuRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(subtitle, fontSize = 13.sp, color = Color(0xFF6B7280))
        }
        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
private fun ModelPickerScreen(
    repo: ProviderRepository,
    engine: FailoverEngine,
    selectedModelId: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var syncedModels by remember { mutableStateOf(repo.getAllSyncedModels()) }
    var syncing by remember { mutableStateOf(false) }
    var syncMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val allModels = remember(syncedModels, query) {
        val base = (DefaultModels.list + syncedModels).distinctBy { it.id }
        if (query.isBlank()) base
        else base.filter {
            it.displayName.contains(query, true) ||
                it.providerId.contains(query, true) ||
                it.providerLabel.contains(query, true) ||
                it.tier.contains(query, true) ||
                it.capabilities.any { c -> c.contains(query, true) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Choisir un modèle",
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Fermer")
            }
        }

        Text(
            "${allModels.size} modèles affichés · ${syncedModels.size} synchronisés" +
                if (repo.getLastSyncTime().isNotBlank()) " · dernière synchro ${repo.getLastSyncTime()}" else "",
            fontSize = 12.sp,
            color = Color(0xFF6B7280)
        )

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    if (!syncing) {
                        syncing = true
                        syncMessage = "Synchronisation en cours..."
                        scope.launch {
                            val report = withContext(Dispatchers.IO) { engine.syncAllModels() }
                            syncedModels = repo.getAllSyncedModels()
                            syncing = false
                            syncMessage = "OK: ${report.totalModels} modèles depuis ${report.successCount} fournisseurs" +
                                if (report.errors.isNotEmpty()) " (${report.errors.size} erreurs)" else ""
                        }
                    }
                },
                enabled = !syncing,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (syncing) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(if (syncing) "Synchronisation..." else "Synchroniser les modèles")
            }
        }

        if (syncMessage.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(syncMessage, fontSize = 12.sp, color = Color(0xFF4B5563))
        }

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Rechercher des modèles...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFF9FAFB), RoundedCornerShape(14.dp)),
            shape = RoundedCornerShape(14.dp)
        )

        Spacer(Modifier.height(10.dp))

        LazyColumn(Modifier.weight(1f)) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect("auto") }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF3F4F6)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, tint = Color(0xFF10B981))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Auto", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            "Le modèle gratuit le plus intelligent avec du quota, avec bascule",
                            fontSize = 13.sp,
                            color = Color(0xFF6B7280)
                        )
                    }
                    if (selectedModelId == "auto") {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF111827))
                    }
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))
            }

            items(allModels) { model ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(model.id) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val providerColor = DefaultProviders.find(model.providerId)?.color ?: 0xFF6B7280
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF3F4F6)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = model.providerLabel.take(1).uppercase(),
                            fontWeight = FontWeight.Bold,
                            color = Color(providerColor)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            model.displayName,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val tags = buildList {
                            add(model.providerLabel)
                            add(model.tier)
                            addAll(model.capabilities)
                        }.joinToString(" · ")
                        Text(tags, fontSize = 12.sp, color = Color(0xFF6B7280))
                    }
                    if (selectedModelId == model.id) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF111827))
                    }
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))
            }
        }
    }
}

@Composable
private fun ProvidersListScreen(
    repo: ProviderRepository,
    refreshTick: Int,
    onSelectProvider: (Provider) -> Unit,
    onClose: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, refreshTick) {
        if (query.isBlank()) DefaultProviders.list
        else DefaultProviders.list.filter {
            it.name.contains(query, true) || it.description.contains(query, true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Ajouter une clé de fournisseur",
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Fermer")
            }
        }

        Text(
            "Free models and limits depend on the provider.",
            fontSize = 13.sp,
            color = Color(0xFF6B7280)
        )

        Spacer(Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFFF9FAFB),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = Color(0xFF111827), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "Les clés ne quittent jamais cet appareil. Elles vivent dans le trousseau sécurisé et ne sont envoyées qu'au fournisseur lui-même.",
                    fontSize = 12.sp,
                    color = Color(0xFF111827)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Rechercher un fournisseur...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        )

        Spacer(Modifier.height(8.dp))

        LazyColumn(Modifier.weight(1f)) {
            items(filtered) { p ->
                val configured = repo.listConfiguredKeyedProviders().contains(p.id)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectProvider(p) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(p.color)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = p.badge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = p.name,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (configured) {
                                Spacer(Modifier.width(6.dp))
                                Text("✓", color = Color(0xFF10B981), fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            text = p.description,
                            fontSize = 13.sp,
                            color = Color(0xFF6B7280),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = Color(0xFF9CA3AF))
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))
            }
        }
    }
}

@Composable
private fun ProviderKeyFormScreen(
    provider: Provider,
    repo: ProviderRepository,
    onSaved: () -> Unit,
    onBack: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    var apiKey by remember { mutableStateOf(repo.getKey(provider.id) ?: "") }
    var label by remember { mutableStateOf(repo.getLabel(provider.id) ?: "Clé ${provider.name}") }
    var customUrl by remember {
        mutableStateOf(repo.getCustomBaseUrl(provider.id) ?: provider.baseUrl)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clickable { onBack() }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                Spacer(Modifier.width(4.dp))
                Text("Retour", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onBack) {
                Icon(Icons.Default.Close, contentDescription = "Fermer")
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(provider.color)),
                contentAlignment = Alignment.Center
            ) {
                Text(provider.badge, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text(provider.name, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        }

        Spacer(Modifier.height(12.dp))

        if (provider.freeKeyUrl.isNotBlank()) {
            val linkText = AnnotatedString(
                text = "Obtenir une clé gratuite : ${provider.freeKeyUrl}",
                spanStyle = SpanStyle(
                    color = Color(0xFF2563EB),
                    textDecoration = TextDecoration.Underline
                )
            )
            Text(
                text = linkText,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                modifier = Modifier.clickable { uriHandler.openUri(provider.freeKeyUrl) }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { uriHandler.openUri(provider.freeKeyUrl) },
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Ouvrir dans le navigateur")
            }
            Spacer(Modifier.height(14.dp))
        }

        if (!provider.requiresKey) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFECFDF5),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Ce fournisseur propose une offre gratuite anonyme : aucune clé n'est obligatoire.",
                    fontSize = 13.sp,
                    color = Color(0xFF065F46),
                    modifier = Modifier.padding(12.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        Text("URL de base (compatible OpenAI)", fontSize = 13.sp, color = Color(0xFF4B5563))
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = customUrl,
            onValueChange = { customUrl = it },
            placeholder = { Text("https://...") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(Modifier.height(12.dp))

        Text(if (provider.requiresKey) "Clé API" else "Clé API (facultative)", fontSize = 13.sp, color = Color(0xFF4B5563))
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            placeholder = { Text(if (provider.id == "google_ai") "AIza..." else "Collez votre clé API...") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(Modifier.height(12.dp))

        Text("Libellé (facultatif)", fontSize = 13.sp, color = Color(0xFF4B5563))
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            placeholder = { Text("Clé ${provider.name}") },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(Modifier.height(18.dp))

        val canSave = !provider.requiresKey || apiKey.isNotBlank() || customUrl.isNotBlank()
        Button(
            onClick = {
                repo.saveKey(
                    providerId = provider.id,
                    apiKey = apiKey.trim(),
                    label = label.trim().ifBlank { "${provider.name} key" },
                    customBaseUrl = customUrl.trim().takeIf { it.isNotBlank() }
                )
                onSaved()
            },
            enabled = canSave,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF1F2937),
                contentColor = Color.White
            )
        ) {
            Text("Valider et enregistrer", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }

        if (repo.getKey(provider.id) != null || repo.getCustomBaseUrl(provider.id) != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    repo.removeKey(provider.id)
                    onSaved()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Supprimer la clé", color = Color(0xFFDC2626))
            }
        }

        Spacer(Modifier.height(16.dp))

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFFF9FAFB),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = Color(0xFF111827))
                Spacer(Modifier.width(12.dp))
                Text(
                    text = if (provider.id == "google_ai") {
                        "Cette clé ne quitte jamais votre appareil. Elle est stockée dans le trousseau sécurisé et envoyée uniquement à Google AI Studio."
                    } else {
                        "Cette clé ne quitte jamais votre appareil. Elle est stockée dans le trousseau sécurisé et envoyée uniquement à ${provider.name}."
                    },
                    fontSize = 13.sp,
                    color = Color(0xFF111827)
                )
            }
        }
    }
}

@Composable
private fun ServerAndLogsScreen(
    repo: ProviderRepository,
    engine: FailoverEngine,
    refreshTick: Int,
    configuredCount: Int,
    onClearLogs: () -> Unit,
    onBack: () -> Unit
) {
    val logs = remember(refreshTick) { repo.getLogs() }
    val catalogCount = remember(refreshTick) { engine.getCatalogModels().size }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
            }
            Text(
                "Serveur API & Catalogue",
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(8.dp))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF18181B),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    StatBox("$catalogCount", "MODELS", Modifier.weight(1f))
                    StatBox("${DefaultProviders.list.size}", "PROVIDERS", Modifier.weight(1f))
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    StatBox("10.1B", "FREE TOKENS PER MONTH", Modifier.weight(1f))
                    StatBox("today", "LIVE FEED UPDATED", Modifier.weight(1f), highlight = true)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFFF9FAFB),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("Frontier models. \$0.", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Serveur local actif : http://127.0.0.1:3001/v1\nClés configurées : $configuredCount\nModèles synchronisés : ${repo.getAllSyncedModels().size}\nDernière synchro : ${repo.getLastSyncTime().ifBlank { "jamais" }}\nCompatible Hefesto, LM Studio, vLLM, CodeAssist.",
                    fontSize = 13.sp,
                    color = Color(0xFF4B5563)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Journal des requêtes (${logs.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onClearLogs) { Text("Effacer") }
        }

        LazyColumn(Modifier.weight(1f)) {
            if (logs.isEmpty()) {
                item {
                    Text("Aucune requête pour le moment.", fontSize = 13.sp, color = Color(0xFF6B7280), modifier = Modifier.padding(vertical = 12.dp))
                }
            }
            items(logs) { log ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (log.success) Color(0xFF10B981) else Color(0xFFEF4444))
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${log.providerName} · ${log.modelName}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (log.success) "OK · ${log.latencyMs} ms" else "Échec (${log.latencyMs} ms) : ${log.message}",
                            fontSize = 12.sp,
                            color = if (log.success) Color(0xFF6B7280) else Color(0xFFDC2626),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                HorizontalDivider(color = Color(0xFFF3F4F6))
            }
        }
    }
}

@Composable
private fun StatBox(value: String, label: String, modifier: Modifier = Modifier, highlight: Boolean = false) {
    Column(modifier = modifier) {
        Text(
            text = value,
            color = if (highlight) Color(0xFF34D399) else Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp
        )
        Text(
            text = label,
            color = Color(0xFF9CA3AF),
            fontSize = 11.sp
        )
    }
}
