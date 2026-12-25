package dz.llmrouter.agent

enum class ProjectType(val id: String, val title: String, val description: String, val promptHint: String) {
    WEB("web", "Page web", "HTML, CSS et JavaScript : pages, catalogues, jeux web.",
        "Cible un projet WEB (HTML/CSS/JS). Crée les fichiers dans un sous-dossier clair, teste avec run_verify kind=html puis kind=html_run. Préfère HTML/Canvas pur sans dépendances externes."),
    APP("app", "Application", "Le type actuel du projet.",
        "Cible une APPLICATION ANDROID native (Kotlin/Java). Tu ne peux pas compiler ici, mais tu peux générer le code source complet, les fichiers Gradle, AndroidManifest, ressources, tests unitaires."),
    GAME("game", "Jeu", "Jeux avec Godot : scènes, GDScript et export en APK installable.",
        "Cible un JEU. Utilise HTML5 Canvas + JS dans un seul index.html (pas de Godot dans cet environnement interne). Inclure score, pause, restart, contrôles clavier et tactiles, animations fluides."),
    UNKNOWN("unknown", "Indécis", "Un projet vide : aucun outil imposé, tout est disponible.",
        "Projet libre. Choisis la meilleure approche selon la demande.");

    companion object {
        fun fromId(id: String): ProjectType = values().firstOrNull { it.id == id } ?: UNKNOWN
    }
}
