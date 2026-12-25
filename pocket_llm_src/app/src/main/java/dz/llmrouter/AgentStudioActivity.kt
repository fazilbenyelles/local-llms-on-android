package dz.llmrouter

import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import dz.llmrouter.agent.ProjectConfig
import dz.llmrouter.data.ProviderRepository
import dz.llmrouter.router.FailoverEngine
import dz.llmrouter.router.LocalApiServer
import dz.llmrouter.ui.AgentScreen
import java.security.SecureRandom

class AgentStudioActivity : ComponentActivity() {
    private var server: LocalApiServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val config = ProjectConfig(applicationContext)
        config.syncFromPocketPrefs()
        if (config.localApiToken.isBlank()) {
            val token = ByteArray(32).also(SecureRandom()::nextBytes)
            config.localApiToken = Base64.encodeToString(token, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        }
        val repo = ProviderRepository(applicationContext)
        val engine = FailoverEngine(repo)
        val localApi = LocalApiServer(3001, engine, config.localApiToken)
        try {
            localApi.start()
            server = localApi
        } catch (error: Exception) {
            Toast.makeText(this, "Le serveur local Agent Studio n'a pas pu démarrer : ${error.message}", Toast.LENGTH_LONG).show()
        }
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    AgentScreen(repo = repo, engine = engine)
                }
            }
        }
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        super.onDestroy()
    }
}
