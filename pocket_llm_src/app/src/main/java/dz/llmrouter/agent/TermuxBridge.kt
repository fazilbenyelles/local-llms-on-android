package dz.llmrouter.agent

import android.content.Context
import android.content.Intent
import java.io.File
import java.util.UUID

class TermuxBridge(private val context: Context) {

    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        const val ACTION_RUN = "com.termux.RUN_COMMAND"
        const val EXTRA_PATH = "com.termux.RUN_COMMAND_PATH"
        const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
        const val WORKSPACE_ROOT = "/sdcard/FazilAgent"
        const val TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash"
    }

    val workspace: File = File(WORKSPACE_ROOT).apply { mkdirs() }

    fun isTermuxInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun canWriteWorkspace(): Boolean {
        return try {
            val test = File(workspace, ".write_test")
            test.writeText("ok")
            val ok = test.exists() && test.readText() == "ok"
            test.delete()
            ok
        } catch (_: Exception) {
            false
        }
    }

    fun runCommand(
        command: String,
        timeoutSec: Int = 180
    ): String {
        if (!isTermuxInstalled()) {
            return "ERREUR: Termux n'est pas installé. Installez-le depuis F-Droid, activez 'Allow external apps to execute commands' dans ses préférences, puis réessayez."
        }
        if (!canWriteWorkspace()) {
            return "ERREUR: Impossible d'écrire dans $WORKSPACE_ROOT. Autorisez le stockage pour FazilBnLLMAPI dans les paramètres Android."
        }

        val id = UUID.randomUUID().toString().replace("-", "").take(10)
        val outFile = File(workspace, ".out_$id")
        val doneFile = File(workspace, ".done_$id")
        outFile.delete()
        doneFile.delete()

        // Le script complet exécuté par Termux via bash
        val wrapped = buildString {
            append("mkdir -p \"$WORKSPACE_ROOT\"\n")
            append("cd \"$WORKSPACE_ROOT\" 2>/dev/null || true\n")
            append("(\n")
            append(command)
            append("\n) > \"${outFile.absolutePath}\" 2>&1\n")
            append("echo \$? > \"${doneFile.absolutePath}\"\n")
        }

        val intent = Intent(ACTION_RUN).apply {
            setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
            putExtra(EXTRA_PATH, TERMUX_BASH)
            putExtra(EXTRA_ARGUMENTS, arrayOf("-c", wrapped))
            putExtra(EXTRA_WORKDIR, "/data/data/com.termux/files/home")
            putExtra(EXTRA_BACKGROUND, true)
            putExtra(EXTRA_SESSION_ACTION, "0")
        }

        try {
            context.startService(intent)
        } catch (e: Exception) {
            return "ERREUR: impossible de contacter Termux (${e.message}). Vérifiez que 'Allow external apps' est activé dans Termux."
        }

        val deadline = System.currentTimeMillis() + timeoutSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            if (doneFile.exists()) {
                Thread.sleep(350)
                val out = try { outFile.readText() } catch (_: Exception) { "" }
                val rc = try { doneFile.readText().trim() } catch (_: Exception) { "?" }
                outFile.delete()
                doneFile.delete()
                val clean = out.trim()
                val body = if (clean.isBlank()) "(aucune sortie)" else clean
                return "$body\n[exit=$rc]"
            }
            Thread.sleep(250)
        }

        outFile.delete()
        doneFile.delete()
        return "TIMEOUT après ${timeoutSec}s. Si Termux n'était pas encore configuré, ouvrez Termux → Paramètres → Préférences → activez 'Allow external apps to execute commands'."
    }
}
