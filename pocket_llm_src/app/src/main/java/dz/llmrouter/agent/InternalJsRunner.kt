package dz.llmrouter.agent

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume

class InternalJsRunner(private val context: Context) {

    suspend fun validateJsSyntax(code: String): String = withContext(Dispatchers.Main) {
        val quoted = JSONObject.quote(code)
        val script = """
            (function(){
              try {
                new Function($quoted);
                return 'JS_OK';
              } catch (e) {
                return 'JS_KO: ' + (e.name || 'Error') + ': ' + (e.message || 'syntax error');
              }
            })();
        """.trimIndent()
        evalInWebView(null, script, waitMs = 250)
    }

    suspend fun runHtmlRuntimeCheck(html: String, waitMs: Long = 900): String = withContext(Dispatchers.Main) {
        val hook = """
            <script>
            window.__fazilErrors = [];
            window.addEventListener('error', function(e){
              window.__fazilErrors.push('ERREUR: ' + (e.message || e.error || 'unknown') + ' @' + (e.lineno || 0));
            });
            window.addEventListener('unhandledrejection', function(e){
              window.__fazilErrors.push('PROMESSE_REJETEE: ' + (e.reason || 'unknown'));
            });
            (function(){
              var oldErr = console.error;
              console.error = function(){
                var msg = Array.prototype.slice.call(arguments).join(' ');
                window.__fazilErrors.push('CONSOLE_ERROR: ' + msg);
                oldErr.apply(console, arguments);
              };
            })();
            </script>
        """.trimIndent()
        val fullHtml = hook + html
        val raw = evalInWebView(fullHtml, "JSON.stringify(window.__fazilErrors || [])", waitMs = waitMs)
        val clean = raw.removeSurrounding("\"").replace("\\\"", "\"")
        if (clean == "[]" || clean.isBlank() || clean == "null") {
            "HTML_RUNTIME_OK: aucune erreur JS détectée"
        } else {
            "HTML_RUNTIME_ERRORS: $clean"
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun evalInWebView(html: String?, js: String, waitMs: Long): String {
        return suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val web = WebView(context)
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.allowFileAccess = true
            web.settings.allowContentAccess = true
            var finished = false

            fun finish(result: String) {
                if (!finished) {
                    finished = true
                    try { web.stopLoading() } catch (_: Exception) {}
                    try { web.destroy() } catch (_: Exception) {}
                    if (cont.isActive) cont.resume(result)
                }
            }

            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    handler.postDelayed({
                        try {
                            view?.evaluateJavascript(js) { value ->
                                val out = value?.trim()?.removeSurrounding("\"") ?: "NO_RESULT"
                                finish(out)
                            }
                        } catch (e: Exception) {
                            finish("ERREUR JS: ${e.message}")
                        }
                    }, waitMs)
                }
            }

            try {
                if (html != null) {
                    web.loadDataWithBaseURL("https://local.app/", html, "text/html", "utf-8", null)
                } else {
                    web.loadDataWithBaseURL("https://local.app/", "<html><body></body></html>", "text/html", "utf-8", null)
                }
            } catch (e: Exception) {
                finish("ERREUR WebView: ${e.message}")
            }
        }
    }
}
