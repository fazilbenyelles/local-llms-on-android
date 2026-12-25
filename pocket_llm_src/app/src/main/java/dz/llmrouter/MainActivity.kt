package dz.llmrouter

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import dz.llmrouter.agent.LocalWorkspace
import dz.llmrouter.data.ProviderRepository
import dz.llmrouter.router.FailoverEngine
import dz.llmrouter.router.LocalApiServer
import dz.llmrouter.ui.AgentScreen

class MainActivity : ComponentActivity() {
    private var server: LocalApiServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingFiles(intent)

        val repo = ProviderRepository(applicationContext)
        val engine = FailoverEngine(repo)
        val srv = LocalApiServer(3001, engine)
        try { srv.start() } catch (_: Exception) {}
        server = srv

        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    AgentScreen(repo = repo, engine = engine)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingFiles(intent)
    }

    private fun handleIncomingFiles(intent: Intent?) {
        if (intent == null) return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                if (uri != null) uris.add(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                if (list != null) uris.addAll(list)
            }
        }
        if (uris.isEmpty()) return
        val ws = LocalWorkspace(applicationContext)
        val names = mutableListOf<String>()
        for (u in uris) {
            FileImportUtil.copyUriToImports(this, u, ws.importsDir)?.let { names.add(it) }
        }
        if (names.isNotEmpty()) {
            val prefs = getSharedPreferences("agent_ui", Context.MODE_PRIVATE)
            val prev = prefs.getString("pending_imports", "") ?: ""
            val newVal = (prev.split("|").filter { it.isNotBlank() } + names).joinToString("|")
            prefs.edit().putString("pending_imports", newVal).apply()
            Toast.makeText(this, "${names.size} fichier(s) importé(s) dans imports/", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        server?.stop()
        super.onDestroy()
    }
}
