package dz.llmrouter.data

data class Provider(
    val id: String,
    val name: String,
    val badge: String,
    val color: Long,
    val baseUrl: String,
    val description: String,
    val freeKeyUrl: String = "",
    val requiresKey: Boolean = true,
    val priority: Int = 50
)

data class AiModel(
    val id: String,
    val displayName: String,
    val providerId: String,
    val providerLabel: String,
    val tier: String,
    val capabilities: List<String>,
    val apiModelId: String
)

object DefaultProviders {
    private fun p(id: String, name: String, badge: String, color: Long, baseUrl: String,
                  description: String, freeKeyUrl: String = "", requiresKey: Boolean = true, priority: Int = 50
    ) = Provider(id, name, badge, color, baseUrl, description, freeKeyUrl, requiresKey, priority)

    val list = listOf(
        p("pocket_local", "Pocket LLM (local)", "L", 0xFF10B981, "http://127.0.0.1:8080/v1",
            "Modèle local hors-ligne — serveur LAN Pocket LLM", requiresKey = true, priority = 0),
        // === TOP fournisseurs gratuits ===
        p("agnes", "Agnes AI", "A", 0xFF6D28D9, "https://apihub.agnes-ai.com/v1/", "Multimodal gratuit · texte, image, vidéo, agent + outils", "https://agnes-ai.com", true, 0),
        p("nvidia", "NVIDIA NIM", "N", 0xFF76B900, "https://integrate.api.nvidia.com/v1/", "Free tier généreux · Llama, DeepSeek, Qwen, Nemotron", "https://build.nvidia.com/settings/api-keys", true, 1),
        p("google_ai", "Google AI Studio", "G", 0xFF4285F4, "https://generativelanguage.googleapis.com/v1beta/openai/", "Gemini 2.5 Pro/Flash gratuits · 1M contexte", "https://aistudio.google.com/apikey", true, 2),
        p("groq", "Groq", "G", 0xFFF55036, "https://api.groq.com/openai/v1/", "Inférence ultra-rapide · Llama 3.3 70B gratuit", "https://console.groq.com/keys", true, 3),
        p("openrouter", "OpenRouter", "O", 0xFF6366F1, "https://openrouter.ai/api/v1/", "Beaucoup de modèles :free + routeur gratuit", "https://openrouter.ai/keys", true, 4),
        p("cerebras", "Cerebras", "C", 0xFFF97316, "https://api.cerebras.ai/v1/", "Le plus rapide · Llama/Qwen gratuits", "https://cloud.cerebras.ai", true, 5),
        p("sambanova", "SambaNova", "S", 0xFFDC2626, "https://api.sambanova.ai/v1/", "Free tier · Llama 3.3 70B / DeepSeek", "https://cloud.sambanova.ai/apis", true, 6),
        p("mistral", "Mistral AI", "M", 0xFFF97316, "https://api.mistral.ai/v1/", "Free tier · Mistral Small/Large", "https://console.mistral.ai/api-keys", true, 7),
        p("github", "GitHub Models", "G", 0xFF111827, "https://models.inference.ai.azure.com/", "GPT-4o, Llama, Phi gratuits avec token GitHub", "https://github.com/settings/tokens", true, 8),
        p("cloudflare", "Cloudflare Workers AI", "C", 0xFFF59E0B, "https://api.cloudflare.com/client/v4/accounts/YOUR_ACCOUNT/ai/v1/", "Llama/Qwen · free quotidien", "https://dash.cloudflare.com/profile/api-tokens", true, 9),
        p("huggingface", "HuggingFace Router", "H", 0xFFF59E0B, "https://router.huggingface.co/v1/", "Routeur multi-modèles · quota gratuit", "https://huggingface.co/settings/tokens", true, 10),
        p("cohere", "Cohere", "C", 0xFF0D9488, "https://api.cohere.ai/compatibility/v1/", "Command R+ · trial gratuit", "https://dashboard.cohere.com/api-keys", true, 11),
        p("together", "Together AI", "T", 0xFF111827, "https://api.together.xyz/v1/", "Llama 3.3 70B gratuit", "https://api.together.ai/settings/api-keys", true, 12),
        p("deepseek", "DeepSeek", "D", 0xFF2563EB, "https://api.deepseek.com/v1/", "DeepSeek Chat & Reasoner (crédit trial)", "https://platform.deepseek.com/api_keys", true, 13),
        p("novita", "Novita AI", "N", 0xFF7C3AED, "https://api.novita.ai/v3/openai/", "Free tier · Llama/Qwen", "https://novita.ai/settings/key-management", true, 14),
        p("hyperbolic", "Hyperbolic", "H", 0xFF0EA5E9, "https://api.hyperbolic.xyz/v1/", "Free crédit · Llama/DeepSeek", "https://app.hyperbolic.xyz/settings", true, 15),
        p("nebius", "Nebius AI Studio", "N", 0xFF4F46E5, "https://api.studio.nebius.ai/v1/", "Free crédit · modèles ouverts", "https://studio.nebius.ai", true, 16),
        p("fireworks", "Fireworks AI", "F", 0xFFEF4444, "https://api.fireworks.ai/inference/v1/", "Crédit trial · modèles OSS", "https://fireworks.ai/account/api-keys", true, 17),
        p("chutes", "Chutes", "C", 0xFF10B981, "https://llm.chutes.ai/v1/", "Modèles gratuits", "https://chutes.ai", true, 18),
        p("targon", "Targon", "T", 0xFF6366F1, "https://api.targon.ai/v1/", "Modèles ouverts", "https://targon.ai", true, 19),
        p("kluster", "Kluster AI", "K", 0xFF8B5CF6, "https://api.kluster.ai/v1/", "Llama/DeepSeek", "https://platform.kluster.ai", true, 20),
        p("xai", "xAI Grok", "X", 0xFF111827, "https://api.x.ai/v1/", "Grok · crédit trial", "https://console.x.ai", true, 21),
        p("perplexity", "Perplexity", "P", 0xFF0EA5E9, "https://api.perplexity.ai/", "Sonar avec recherche web · crédit trial", "https://www.perplexity.ai/settings/api", true, 22),

        // === Search ===
        p("firecrawl", "Firecrawl Search", "F", 0xFFEF4444, "", "Recherche web pour le chat, crédits mensuels gratuits", "https://firecrawl.dev", true, 30),
        p("linkup", "Linkup Search", "L", 0xFF22C55E, "", "Recherche web pour le chat, crédits mensuels gratuits", "https://linkup.so", true, 31),
        p("serp", "SerpSearch", "S", 0xFF2563EB, "", "Recherche web pour le chat, crédits mensuels gratuits", "https://serpapi.com", true, 32),
        p("brave", "Brave Search", "B", 0xFFF97316, "", "Recherche web pour le chat, crédits mensuels gratuits", "https://brave.com/search/api", true, 33),
        p("outcrawl", "Outcrawl Search", "O", 0xFF14B8A6, "", "Recherche web pour le chat, crédits mensuels gratuits", "https://outcrawl.com", true, 34),
        p("tavily", "Tavily Search", "T", 0xFFF59E0B, "", "Recherche web pour le chat, crédits mensuels gratuits", "https://tavily.com", true, 35),
        p("exa", "Exa Search", "E", 0xFF3B82F6, "", "Recherche web pour le chat, crédits mensuels gratuits", "https://exa.ai", true, 36),

        // === Longue traîne FreeLLMAPI ===
        p("novai", "NovAI", "N", 0xFF8B5CF6, "", "Free models and limits depend on the provider.", "https://novai.chat", true, 40),
        p("freeinference", "FreeInference", "F", 0xFF991B1B, "", "Free models and limits depend on the provider.", "https://freeinference.ai", true, 41),
        p("freemodel", "FreeModel", "F", 0xFF22C55E, "", "Free models and limits depend on the provider.", "https://freemodel.dev", true, 42),
        p("powertokens", "PowerTokens", "P", 0xFF7C3AED, "", "Free models and limits depend on the provider.", "https://powertokens.ai", true, 43),
        p("rime", "Rime", "R", 0xFFEA580C, "", "Free models and limits depend on the provider.", "https://rime.ai", true, 44),
        p("freeai", "Free.ai", "F", 0xFF16A34A, "", "Free models and limits depend on the provider.", "https://free.ai", true, 45),
        p("blockrun", "BlockRun", "B", 0xFF7C3AED, "", "Free models and limits depend on the provider.", "https://blockrun.ai", true, 46),
        p("moondream", "Moondream", "M", 0xFF4F46E5, "", "Free models and limits depend on the provider.", "https://moondream.ai", true, 47),
        p("apinex", "APINex", "A", 0xFF06B6D4, "", "Free models and limits depend on the provider.", "https://apinex.io", true, 48),
        p("iteracompute", "IteraCompute", "I", 0xFFF59E0B, "", "Free models and limits depend on the provider.", "https://iteracompute.com", true, 49),
        p("kenari", "Kenari", "K", 0xFFD97706, "", "Free models and limits depend on the provider.", "https://kenari.ai", true, 50),
        p("kiosapi", "KiosAPI", "K", 0xFF15803D, "", "Free models and limits depend on the provider.", "https://kiosapi.com", true, 51),
        p("jamai", "JamAI Base", "J", 0xFF0D9488, "", "Free models and limits depend on the provider.", "https://jamaibase.com", true, 52),
        p("nabh", "nabh.cloud", "N", 0xFF0284C7, "", "Free models and limits depend on the provider.", "https://nabh.cloud", true, 53),
        p("nararouter", "NaraRouter", "N", 0xFF2563EB, "", "Free models and limits depend on the provider.", "https://nararouter.com", true, 54),
        p("speka", "Speka", "S", 0xFFD97706, "", "Free models and limits depend on the provider.", "https://speka.ai", true, 55),
        p("typhoon", "Typhoon", "T", 0xFFDC2626, "", "Free models and limits depend on the provider.", "https://opentyphoon.ai", true, 56),
        p("plugsky", "Plugsky", "P", 0xFF0284C7, "", "Free models and limits depend on the provider.", "https://plugsky.com", true, 57),
        p("inferbase", "Inferbase", "I", 0xFF2563EB, "", "Free models and limits depend on the provider.", "https://inferbase.ai", true, 58),
        p("simplellm", "SimpleLLM", "S", 0xFF0D9488, "", "Free models and limits depend on the provider.", "https://simplellm.dev", true, 59),
        p("llmtr", "LLMTR", "L", 0xFF16A34A, "", "Free models and limits depend on the provider.", "https://llmtr.com", true, 60),
        p("gizmo", "Gizmo", "G", 0xFF0284C7, "", "Free models and limits depend on the provider.", "https://gizmo.ai", true, 61),
        p("agnes", "Agnes AI", "A", 0xFF6D28D9, "https://apihub.agnes-ai.com/v1/", "Multimodal gratuit · texte, image, vidéo, agent + outils", "https://agnes-ai.com", true, 0),

        // === Providers sans clé ===
        p("pollinations", "Pollinations", "P", 0xFF10B981, "https://text.pollinations.ai/openai", "Toujours gratuit · sans clé · endpoint OpenAI", "https://pollinations.ai", false, 100),
        p("kilo", "Kilo", "K", 0xFFFACC15, "https://api.kilo.ai/api/openrouter/v1/", "Offre gratuite anonyme (auto-sync requis)", "https://kilo.ai", false, 101),
        p("ovh", "OVH AI Endpoints", "O", 0xFF0050D1, "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/", "Offre gratuite anonyme (auto-sync requis)", "https://endpoints.ai.cloud.ovh.net", false, 102),
        p("aihorde", "AI Horde", "A", 0xFF3B82F6, "https://aihorde.net/api/v2/", "Offre gratuite anonyme (auto-sync requis)", "https://aihorde.net", false, 103),
        p("parallel", "Parallel Search", "P", 0xFF3B82F6, "", "Recherche web, fonctionne sans clé", "", false, 104),
        p("keenable", "Keenable Search", "K", 0xFF8B5CF6, "", "Recherche web, fonctionne sans clé", "", false, 105),

        p("custom", "Personnalisé (compatible OpenAI)", "⚙", 0xFF475569, "", "llama.cpp, LM Studio, vLLM, n'importe quelle URL", "", false, 999)
    )

    fun find(id: String): Provider? = list.firstOrNull { it.id == id }
}

object DefaultModels {
    val list = listOf(
        AiModel("pocket_default", "Modèle local Pocket LLM", "pocket_local", "pocket_local", "Local", listOf("offline"), "local-model"),
        // ===== AGNES (priorité max : gratuit et multimodal) =====
        AiModel("agnes_30_flash", "Agnes 3.0 Flash (Agent)", "agnes", "agnes", "Frontier", listOf("outils", "vision", "raisonnement"), "agnes-3.0-flash"),
        AiModel("agnes_25_flash", "Agnes 2.5 Flash (Agent)", "agnes", "agnes", "Frontier", listOf("outils", "vision", "code"), "agnes-2.5-flash"),
        AiModel("agnes_30_pro", "Agnes 3.0 Pro", "agnes", "agnes", "Frontier", listOf("outils", "raisonnement"), "agnes-3.0-pro"),
        AiModel("agnes_25_pro", "Agnes 2.5 Pro", "agnes", "agnes", "Frontier", listOf("outils", "raisonnement"), "agnes-2.5-pro"),
        AiModel("agnes_20_flash", "Agnes 2.0 Flash", "agnes", "agnes", "Large", listOf("outils", "vision"), "agnes-2.0-flash"),

        // ===== NVIDIA =====
        AiModel("nvidia_deepseek_r1", "DeepSeek R1 (NVIDIA)", "nvidia", "nvidia", "Frontier", listOf("raisonnement", "code"), "deepseek-ai/deepseek-r1"),
        AiModel("nvidia_qwen_coder", "Qwen2.5 Coder 32B (NVIDIA)", "nvidia", "nvidia", "Frontier", listOf("code", "outils"), "qwen/qwen2.5-coder-32b-instruct"),
        AiModel("nvidia_llama33", "Llama 3.3 70B (NVIDIA)", "nvidia", "nvidia", "Frontier", listOf("outils"), "meta/llama-3.3-70b-instruct"),
        AiModel("nvidia_llama405", "Llama 3.1 405B (NVIDIA)", "nvidia", "nvidia", "Frontier", listOf("outils"), "meta/llama-3.1-405b-instruct"),

        // ===== Google AI Studio =====
        AiModel("google_gemini25_flash", "Gemini 2.5 Flash (Google)", "google_ai", "google", "Frontier", listOf("outils", "vision"), "gemini-2.5-flash"),
        AiModel("google_gemini25_pro", "Gemini 2.5 Pro (Google)", "google_ai", "google", "Frontier", listOf("outils", "vision"), "gemini-2.5-pro"),
        AiModel("google_gemini20_flash", "Gemini 2.0 Flash (Google)", "google_ai", "google", "Frontier", listOf("outils", "vision"), "gemini-2.0-flash"),

        // ===== Groq =====
        AiModel("groq_llama33", "Llama 3.3 70B (Groq)", "groq", "groq", "Frontier", listOf("outils"), "llama-3.3-70b-versatile"),
        AiModel("groq_llama31_8b", "Llama 3.1 8B Instant (Groq)", "groq", "groq", "Large", listOf("outils"), "llama-3.1-8b-instant"),
        AiModel("groq_kimi", "Kimi K2 (Groq)", "groq", "groq", "Frontier", listOf("outils"), "moonshotai/kimi-k2-instruct"),

        // ===== OpenRouter =====
        AiModel("openrouter_free", "OpenRouter Free Router", "openrouter", "openrouter", "Frontier", listOf("outils"), "openrouter/free"),
        AiModel("openrouter_deepseek_r1", "DeepSeek R1 Free (OpenRouter)", "openrouter", "openrouter", "Frontier", listOf("raisonnement"), "deepseek/deepseek-r1:free"),

        // ===== Cerebras =====
        AiModel("cerebras_qwen3", "Qwen 3 32B (Cerebras)", "cerebras", "cerebras", "Frontier", listOf("outils"), "qwen-3-32b"),
        AiModel("cerebras_llama31", "Llama 3.1 8B (Cerebras)", "cerebras", "cerebras", "Large", listOf("outils"), "llama3.1-8b"),

        // ===== SambaNova =====
        AiModel("sambanova_llama33", "Llama 3.3 70B (SambaNova)", "sambanova", "sambanova", "Frontier", listOf("outils"), "Meta-Llama-3.3-70B-Instruct"),

        // ===== Mistral =====
        AiModel("mistral_small", "Mistral Small (Mistral)", "mistral", "mistral", "Large", listOf("outils"), "mistral-small-latest"),

        // ===== GitHub Models =====
        AiModel("github_gpt4o", "GPT-4o (GitHub Models)", "github", "github", "Frontier", listOf("outils", "vision"), "gpt-4o"),

        // ===== DeepSeek / Together =====
        AiModel("deepseek_chat", "DeepSeek Chat", "deepseek", "deepseek", "Large", listOf("outils"), "deepseek-chat"),
        AiModel("deepseek_reasoner", "DeepSeek Reasoner", "deepseek", "deepseek", "Frontier", listOf("raisonnement"), "deepseek-reasoner"),
        AiModel("together_llama33", "Llama 3.3 70B (Together)", "together", "together", "Large", listOf("outils"), "meta-llama/Llama-3.3-70B-Instruct-Turbo"),

        // ===== Pollinations (sans clé) =====
        AiModel("pollinations_openai", "OpenAI (Pollinations)", "pollinations", "pollinations", "Frontier", listOf("outils"), "openai"),
        AiModel("pollinations_deepseek", "DeepSeek (Pollinations)", "pollinations", "pollinations", "Large", listOf("outils"), "deepseek"),
        AiModel("pollinations_mistral", "Mistral (Pollinations)", "pollinations", "pollinations", "Medium", listOf("outils"), "mistral"),

        // ===== Custom =====
        AiModel("custom_default", "Modèle personnalisé", "custom", "custom", "Medium", listOf("outils"), "gpt-4o-mini")
    )

    fun find(id: String): AiModel? = list.firstOrNull { it.id == id }

    fun dynamicModel(providerId: String, apiModelId: String): AiModel {
        val lower = apiModelId.lowercase()
        val caps = when {
            lower.contains("vl") || lower.contains("vision") || lower.contains("omni") || lower.contains("flash") || lower.contains("pro") -> listOf("vision", "outils")
            lower.contains("reason") || lower.contains("r1") || lower.contains("thinking") || lower.contains("qwq") -> listOf("raisonnement")
            lower.contains("coder") || lower.contains("code") -> listOf("code")
            else -> listOf("outils")
        }
        val tier = when {
            lower.contains("pro") || lower.contains("opus") || lower.contains("ultra") || lower.contains("405b") || lower.contains("r1") || lower.contains("qwq") -> "Frontier"
            lower.contains("70b") || lower.contains("72b") || lower.contains("120b") || lower.contains("coder") || lower.contains("flash") -> "Large"
            lower.contains("8b") || lower.contains("mini") || lower.contains("nano") || lower.contains("small") -> "Small"
            else -> "Dynamique"
        }
        return AiModel(
            id = "dyn|$providerId|$apiModelId",
            displayName = apiModelId,
            providerId = providerId,
            providerLabel = providerId,
            tier = tier,
            capabilities = caps,
            apiModelId = apiModelId
        )
    }

    fun parseDynamicId(id: String): Pair<String, String>? {
        if (!id.startsWith("dyn|")) return null
        val rest = id.removePrefix("dyn|")
        val idx = rest.indexOf('|')
        if (idx <= 0) return null
        val providerId = rest.substring(0, idx)
        val apiModelId = rest.substring(idx + 1)
        if (providerId.isBlank() || apiModelId.isBlank()) return null
        return providerId to apiModelId
    }
}
