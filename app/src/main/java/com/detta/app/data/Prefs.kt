package com.detta.app.data

import android.content.Context
import android.content.SharedPreferences

/** Impostazioni persistenti dell'app (SharedPreferences). */
class Prefs private constructor(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("detta_prefs", Context.MODE_PRIVATE)

    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) { sp.edit().putBoolean("onboarding_done", v).apply() }

    var selectedModel: String
        get() = sp.getString("selected_model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) { sp.edit().putString("selected_model", v).apply() }

    var language: String
        get() = sp.getString("language", "auto") ?: "auto"
        set(v) { sp.edit().putString("language", v).apply() }

    /** "auto" = tieni premuto oppure tocca, "hold" = solo tieni premuto, "toggle" = solo tocca. */
    var activationMode: String
        get() = sp.getString("activation_mode", "auto") ?: "auto"
        set(v) { sp.edit().putString("activation_mode", v).apply() }

    var bubbleEnabled: Boolean
        get() = sp.getBoolean("bubble_enabled", true)
        set(v) { sp.edit().putBoolean("bubble_enabled", v).apply() }

    var bubbleOnlyWithField: Boolean
        get() = sp.getBoolean("bubble_only_field", true)
        set(v) { sp.edit().putBoolean("bubble_only_field", v).apply() }

    /** Colore principale dell'app (id della palette in ThemeColors); "rosa" di default. */
    var themeColor: String
        get() = sp.getString("theme_color", null)
            ?: sp.getString("bubble_color", null)
            ?: "rosa"
        set(v) { sp.edit().putString("theme_color", v).apply() }

    var hapticFeedback: Boolean
        get() = sp.getBoolean("haptic_feedback", true)
        set(v) { sp.edit().putBoolean("haptic_feedback", v).apply() }

    var appendSpace: Boolean
        get() = sp.getBoolean("append_space", false)
        set(v) { sp.edit().putBoolean("append_space", v).apply() }

    var vadEnabled: Boolean
        get() = sp.getBoolean("vad_enabled", true)
        set(v) { sp.edit().putBoolean("vad_enabled", v).apply() }

    /** Pulizia del testo: toglie riempitivi, ripetizioni e autocorrezioni. */
    var cleanupEnabled: Boolean
        get() = sp.getBoolean("cleanup_enabled", true)
        set(v) { sp.edit().putBoolean("cleanup_enabled", v).apply() }

    /** Mani libere: la registrazione si ferma da sola dopo una pausa di silenzio. */
    var autoStopEnabled: Boolean
        get() = sp.getBoolean("auto_stop", true)
        set(v) { sp.edit().putBoolean("auto_stop", v).apply() }

    /** Comandi vocali di punteggiatura ("virgola", "punto", "a capo"...). */
    var voicePunctuation: Boolean
        get() = sp.getBoolean("voice_punctuation", false)
        set(v) { sp.edit().putBoolean("voice_punctuation", v).apply() }

    /** Dizionario personale: parole e nomi che la pulizia non deve cambiare. */
    var dictionary: List<String>
        get() = sp.getString("personal_dictionary", "")
            ?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        set(v) { sp.edit().putString("personal_dictionary", v.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")).apply() }

    /** Filtro app per la bolla: "all", "only" (solo in bubbleApps) o "exclude" (ovunque tranne bubbleApps). */
    var bubbleAppMode: String
        get() = sp.getString("bubble_app_mode", "all") ?: "all"
        set(v) { sp.edit().putString("bubble_app_mode", v).apply() }

    var bubbleApps: Set<String>
        get() = sp.getStringSet("bubble_apps", emptySet())?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("bubble_apps", v.toSet()).apply() }

    /** true se la bolla può comparire nell'app [pkg], secondo il filtro app. */
    fun isBubbleAllowedIn(pkg: String?): Boolean {
        val mode = bubbleAppMode
        if (mode != "only" && mode != "exclude") return true
        if (pkg.isNullOrBlank()) return true
        val listed = pkg in bubbleApps
        return if (mode == "only") listed else !listed
    }

    /** Controllo automatico degli aggiornamenti. */
    var autoUpdate: Boolean
        get() = sp.getBoolean("auto_update", true)
        set(v) { sp.edit().putBoolean("auto_update", v).apply() }

    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(v) { sp.edit().putLong("last_update_check", v).apply() }

    var notifiedUpdateVersion: String
        get() = sp.getString("notified_update_version", "") ?: ""
        set(v) { sp.edit().putString("notified_update_version", v).apply() }

    /** Consenso esplicito all'uso del servizio di Accessibilità (mostrato prima di aprire le impostazioni). */
    var accessibilityConsent: Boolean
        get() = sp.getBoolean("accessibility_consent", false)
        set(v) { sp.edit().putBoolean("accessibility_consent", v).apply() }

    /** Data e ora del consenso ad Accessibilità (millisecondi, 0 se assente). */
    var accessibilityConsentAt: Long
        get() = sp.getLong("accessibility_consent_at", 0L)
        set(v) { sp.edit().putLong("accessibility_consent_at", v).apply() }

    var bubbleX: Int
        get() = sp.getInt("bubble_x", -1)
        set(v) { sp.edit().putInt("bubble_x", v).apply() }

    var bubbleY: Int
        get() = sp.getInt("bubble_y", -1)
        set(v) { sp.edit().putInt("bubble_y", v).apply() }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val DEFAULT_MODEL = "parakeet-v3"

        @Volatile
        private var instance: Prefs? = null

        fun get(context: Context): Prefs =
            instance ?: synchronized(this) {
                instance ?: Prefs(context).also { instance = it }
            }

        fun init(context: Context) {
            get(context)
        }
    }
}

val Context.prefs: Prefs
    get() = Prefs.get(this)
