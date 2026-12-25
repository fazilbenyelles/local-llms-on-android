package dz.llmrouter.agent

enum class WorkMode(val id: String, val title: String, val description: String) {
    REVIEW("review", "Réviser", "Il te demande la permission avant de créer, modifier ou supprimer."),
    PLAN("plan", "Plan", "Lit seulement et propose un plan avec des tâches : ne touche pas aux fichiers. Tu le relis, l'ajustes et choisis comment l'exécuter."),
    AUTO("auto", "Auto", "Applique les changements sans demander ; ne s'arrête que devant l'irréversible.");

    companion object {
        fun fromId(id: String): WorkMode = values().firstOrNull { it.id == id } ?: AUTO
    }
}
