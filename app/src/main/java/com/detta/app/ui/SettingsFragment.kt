package com.detta.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.detta.app.BuildConfig
import com.detta.app.MainActivity
import com.detta.app.R
import com.detta.app.Refreshable
import com.detta.app.asr.AsrModel
import com.detta.app.asr.ModelCatalog
import com.detta.app.asr.ModelRepository
import com.detta.app.data.prefs
import com.detta.app.databinding.FragmentSettingsBinding
import com.detta.app.service.DictationAccessibilityService
import com.detta.app.service.DictationController
import com.detta.app.service.DictationState
import com.detta.app.service.FloatingBubbleService
import com.detta.app.update.UpdateManager
import com.detta.app.util.CrashLog
import com.detta.app.util.Permissions
import com.detta.app.util.copyToClipboard
import com.detta.app.util.dp
import com.detta.app.util.formatMB
import com.detta.app.util.themeColor
import com.detta.app.util.toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsFragment : Fragment(R.layout.fragment_settings), Refreshable {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private var updateStatusView: TextView? = null
    private var updateNoteView: TextView? = null
    private var updateActionButton: MaterialButton? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentSettingsBinding.bind(view)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                UpdateManager.state.collect { renderUpdate(it) }
            }
        }
        build()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun refresh() {
        if (_binding == null) return
        build()
    }

    override fun onDestroyView() {
        updateStatusView = null
        updateNoteView = null
        updateActionButton = null
        _binding = null
        super.onDestroyView()
    }

    private fun build() {
        val b = _binding ?: return
        val c = requireContext()
        val p = c.prefs
        b.settingsRows.removeAllViews()
        updateStatusView = null
        updateNoteView = null
        updateActionButton = null

        // ---------- Dettatura ----------
        addSection(c, b.settingsRows, "Dettatura")
        val dettatura = addCard(c, b.settingsRows)
        val selectedModel = ModelCatalog.byId(p.selectedModel)
        val activeLabel = if (selectedModel != null && ModelRepository.isInstalled(selectedModel.id)) selectedModel.name else "Nessuno · scegli"
        addValueRow(c, dettatura, "Modello attivo", activeLabel) { (activity as? MainActivity)?.openModels() }
        addDivider(c, dettatura)
        val whisper = selectedModel?.kind == AsrModel.Kind.WHISPER
        addValueRow(
            c,
            dettatura,
            "Lingua",
            if (whisper) ModelCatalog.languageLabel(p.language) else "Automatica",
            subtitle = if (whisper) null else "Parakeet riconosce la lingua da solo.",
            enabled = whisper,
        ) { showLanguageDialog() }
        addDivider(c, dettatura)
        addValueRow(c, dettatura, "Attivazione", activationLabel(p.activationMode)) { showActivationDialog() }
        addDivider(c, dettatura)
        addSwitchRow(c, dettatura, "Ripulisci il testo", "Toglie riempitivi («ehm», «cioè»), ripetizioni e autocorrezioni («sabato, no, domenica», «scusa no», «non sabato, ma domenica»).", p.cleanupEnabled) { p.cleanupEnabled = it }
        addDivider(c, dettatura)
        addSwitchRow(
            c,
            dettatura,
            "Punteggiatura vocale",
            "Trasforma i comandi dettati in segni: «virgola», «punto», «punto interrogativo», «punto esclamativo», «due punti», «punto e virgola», «a capo», «punto e a capo».",
            p.voicePunctuation,
        ) { p.voicePunctuation = it }
        addDivider(c, dettatura)
        val dict = p.dictionary
        addValueRow(
            c,
            dettatura,
            "Dizionario personale",
            when (dict.size) {
                0 -> "Nessuna"
                1 -> "1 parola"
                else -> "${dict.size} parole"
            },
            subtitle = "Nomi e parole che la pulizia non deve cambiare.",
        ) { showDictionaryDialog() }
        addDivider(c, dettatura)
        addSwitchRow(c, dettatura, "Aggiungi spazio finale", "Mette uno spazio dopo il testo inserito.", p.appendSpace) { p.appendSpace = it }
        addDivider(c, dettatura)
        addSwitchRow(c, dettatura, "Filtro del silenzio (VAD)", "Taglia le pause con Silero VAD.", p.vadEnabled) { p.vadEnabled = it }
        addDivider(c, dettatura)
        addSwitchRow(
            c,
            dettatura,
            "Mani libere (fermata automatica)",
            "Dopo che hai parlato, la registrazione si ferma da sola se fai silenzio per circa 2 secondi e passa alla trascrizione.",
            p.autoStopEnabled,
        ) { p.autoStopEnabled = it }

        // ---------- Tema ----------
        addSection(c, b.settingsRows, "Tema")
        val tema = addCard(c, b.settingsRows)
        addValueRow(
            c,
            tema,
            "Colore dell'app",
            ThemeColors.label(p.themeColor),
            subtitle = "Cambia il colore principale di Detta. Di base è rosa.",
        ) { showThemeColorDialog() }

        // ---------- Bolla e feedback ----------
        addSection(c, b.settingsRows, "Bolla e feedback")
        val bolla = addCard(c, b.settingsRows)
        addSwitchRow(c, bolla, "Bolla flottante", "Un pulsante sopra le altre app per dettare al volo.", p.bubbleEnabled) { checked ->
            p.bubbleEnabled = checked
            if (checked) {
                if (!Permissions.hasOverlay(c)) {
                    Permissions.openOverlaySettings(c)
                    c.toast("Consenti la sovrapposizione, poi torna qui.")
                } else {
                    FloatingBubbleService.start(c)
                    if (p.bubbleOnlyWithField && !DictationAccessibilityService.connected) {
                        c.toast("La bolla compare quando tocchi un campo di testo: attiva Accessibilità.")
                    }
                }
            }
        }
        addDivider(c, bolla)
        addSwitchRow(
            c,
            bolla,
            "Solo con campo di testo attivo",
            "Mostra la bolla solo quando tocchi un campo di testo modificabile. Richiede Accessibilità attiva: senza, la bolla resta nascosta.",
            p.bubbleOnlyWithField,
            enabled = p.bubbleEnabled,
        ) { p.bubbleOnlyWithField = it }
        addDivider(c, bolla)
        addValueRow(
            c,
            bolla,
            "App con la bolla",
            bubbleAppsLabel(p.bubbleAppMode, p.bubbleApps.size),
            subtitle = "Scegli in quali app mostrare la bolla: in tutte, solo in alcune o in tutte tranne alcune.",
            enabled = p.bubbleEnabled,
        ) { showBubbleAppsDialog() }
        addDivider(c, bolla)
        addSwitchRow(c, bolla, "Feedback aptico", "Una piccola vibrazione quando inizia e finisce la dettatura.", p.hapticFeedback) { p.hapticFeedback = it }

        // ---------- Permessi ----------
        addSection(c, b.settingsRows, "Permessi")
        val perm = addCard(c, b.settingsRows)
        val hasMic = Permissions.hasMic(c)
        addValueRow(c, perm, "Microfono", if (hasMic) "Concesso" else "Da attivare", valueOk = hasMic) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        addDivider(c, perm)
        val hasOverlay = Permissions.hasOverlay(c)
        addValueRow(c, perm, "Sovrapposizione", if (hasOverlay) "Concesso" else "Da attivare", valueOk = hasOverlay) {
            Permissions.openOverlaySettings(c)
        }
        addDivider(c, perm)
        val hasAcc = Permissions.isAccessibilityEnabled(c)
        addValueRow(c, perm, "Accessibilità", if (hasAcc) "Attivo" else "Da attivare", valueOk = hasAcc) {
            AccessibilityConsent.request(c)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            addDivider(c, perm)
            val hasNotif = Permissions.hasNotifications(c)
            addValueRow(c, perm, "Notifiche", if (hasNotif) "Consentite" else "Da attivare", valueOk = hasNotif) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // ---------- Aggiornamenti (solo canale GitHub) ----------
        if (BuildConfig.UPDATER_ENABLED) {
            addSection(c, b.settingsRows, "Aggiornamenti")
            val agg = addCard(c, b.settingsRows)
            addSwitchRow(c, agg, "Aggiornamenti automatici", "Controlla all'avvio se c'è una nuova versione e avvisa.", p.autoUpdate) { checked ->
                p.autoUpdate = checked
                if (checked) UpdateManager.checkIfDue()
            }
            addDivider(c, agg)
            addUpdateBlock(c, agg)
            renderUpdate(UpdateManager.state.value)
        }

        // ---------- Informazioni ----------
        addSection(c, b.settingsRows, "Informazioni")
        val info = addCard(c, b.settingsRows)
        info.addView(TextView(c).apply {
            text = "Detta ${versionName(c)} · Dettatura offline per Android.\n\n" +
                "Progetto open source con licenza MIT. Motore: sherpa-onnx · Silero VAD · Whisper (OpenAI) · Parakeet (NVIDIA).\n" +
                if (BuildConfig.UPDATER_ENABLED) {
                    "La voce e i testi restano sul telefono. Le uniche connessioni sono i modelli (Hugging Face) e gli aggiornamenti (GitHub)."
                } else {
                    "La voce e i testi restano sul telefono. L'unica connessione è il download dei modelli (Hugging Face); gli aggiornamenti arrivano da Google Play."
                }
            setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
            textSize = 13f
            setLineSpacing(0f, 1.3f)
            setPadding(c.dp(18), c.dp(16), c.dp(18), c.dp(12))
        })
        addDivider(c, info)
        addValueRow(c, info, "Privacy policy", "Apri") { openUrl(c, PRIVACY_URL) }
        addDivider(c, info)
        addValueRow(c, info, "Licenze e note", "Apri") { showLicensesDialog() }
        addDivider(c, info)
        addValueRow(c, info, "Impostazioni di sistema dell'app", "Apri") { Permissions.openAppDetails(c) }
        addDivider(c, info)
        addValueRow(c, info, "Rivedi la configurazione iniziale", "Apri") { (activity as? MainActivity)?.restartOnboarding() }
        addDivider(c, info)
        addValueRow(
            c,
            info,
            "Avvio automatico e batteria",
            "Suggerimento",
            subtitle = "Alcuni produttori chiudono i servizi in background: se la bolla scompare, consenti l'avvio automatico e togli Detta dall'ottimizzazione batteria.",
        ) { Permissions.openAppDetails(c) }
        addDivider(c, info)
        addValueRow(
            c,
            info,
            "Diagnostica: ultimo errore",
            if (CrashLog.readDiagnostics() != null) "Mostra" else "Nessuno",
            subtitle = "Se l'app si è chiusa o qualcosa non ha funzionato, qui trovi i dettagli da copiare.",
        ) { showCrashDialog() }
        addDivider(c, info)
        addValueRow(
            c,
            info,
            "Diagnostica: ultima trascrizione",
            "Grezzo / pulito",
            subtitle = "Il testo del modello e il testo dopo la pulizia, per capire cosa cambia.",
        ) { showTranscriptionDialog() }
        addDivider(c, info)
        addValueRow(
            c,
            info,
            "Diagnostica: bolla",
            "Mostra",
            subtitle = "Stato della bolla e del rilevamento del campo di testo, da copiare se qualcosa non torna.",
        ) { showBubbleDialog() }
    }

    // ---------- Privacy, licenze e link ----------

    private fun openUrl(c: Context, url: String) {
        try {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) {
            c.copyToClipboard("Detta", url)
            c.toast("Nessuna app per aprire il link: indirizzo copiato negli appunti.")
        }
    }

    private fun showLicensesDialog() {
        val c = context ?: return
        val text = try {
            c.assets.open("licenses/THIRD_PARTY_NOTICES.txt").bufferedReader().use { it.readText() }
        } catch (_: Throwable) {
            null
        }
        if (text == null) {
            c.toast("File delle licenze non trovato.")
            return
        }
        val view = ScrollView(c).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.6f).toInt(),
            )
            addView(TextView(c).apply {
                this.text = text
                textSize = 11f
                setTextColor(ContextCompat.getColor(c, R.color.ink))
                setLineSpacing(0f, 1.15f)
                setTextIsSelectable(true)
                setPadding(c.dp(20), c.dp(8), c.dp(20), c.dp(8))
            })
        }
        MaterialAlertDialogBuilder(c)
            .setTitle("Licenze e note")
            .setView(view)
            .setPositiveButton("Chiudi", null)
            .show()
    }

    // ---------- Diagnostica ----------

    private fun showCrashDialog() {
        val c = context ?: return
        val text = CrashLog.readDiagnostics()
        if (text == null) {
            c.toast("Nessun errore registrato.")
            return
        }
        MaterialAlertDialogBuilder(c)
            .setTitle("Ultimo errore")
            .setMessage(text)
            .setPositiveButton("Copia") { _, _ ->
                c.copyToClipboard("Detta errore", text)
                c.toast("Dettagli copiati negli appunti.")
            }
            .setNeutralButton("Elimina") { _, _ ->
                CrashLog.clearCrash()
                refresh()
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun showBubbleDialog() {
        val c = context ?: return
        val p = c.prefs
        val accOn = Permissions.isAccessibilityEnabled(c)
        val text = buildString {
            append("Detta ").append(versionName(c)).append('\n')
            append("Accessibilità attiva: ").append(if (accOn) "sì" else "no").append('\n')
            append("Servizio Accessibilità collegato: ").append(if (DictationAccessibilityService.connected) "sì" else "no").append('\n')
            append("Campo di testo selezionato ora: ").append(if (DictationAccessibilityService.editableFocused.value) "sì" else "no").append('\n')
            append("Bolla flottante accesa: ").append(if (p.bubbleEnabled) "sì" else "no").append('\n')
            append("Solo con campo di testo attivo: ").append(if (p.bubbleOnlyWithField) "sì" else "no").append('\n')
            append("Filtro app bolla: ").append(bubbleAppsLabel(p.bubbleAppMode, p.bubbleApps.size)).append('\n')
            append("App in primo piano: ").append(DictationAccessibilityService.currentPackage.value ?: "non nota").append('\n')
            append("Servizio bolla in esecuzione: ").append(if (FloatingBubbleService.isRunning) "sì" else "no").append('\n')
            append("Bolla visibile ora: ").append(if (FloatingBubbleService.bubbleShown) "sì" else "no").append('\n')
            append("Stato dettatura: ").append(
                when (DictationController.state.value) {
                    DictationState.Idle -> "in attesa"
                    is DictationState.Recording -> "registrazione"
                    is DictationState.Transcribing -> "trascrizione"
                },
            ).append('\n')
            append("Sovrapposizione consentita: ").append(if (Permissions.hasOverlay(c)) "sì" else "no")
            CrashLog.readEvents()?.let { events ->
                append("\n\nUltimi eventi:\n").append(events)
            }
        }
        MaterialAlertDialogBuilder(c)
            .setTitle("Stato della bolla")
            .setMessage(text)
            .setPositiveButton("Copia") { _, _ ->
                c.copyToClipboard("Detta bolla", text)
                c.toast("Dettagli copiati negli appunti.")
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun showTranscriptionDialog() {
        val c = context ?: return
        val text = CrashLog.readTranscription()
        if (text == null) {
            c.toast("Nessuna trascrizione registrata.")
            return
        }
        MaterialAlertDialogBuilder(c)
            .setTitle("Ultima trascrizione")
            .setMessage(text)
            .setPositiveButton("Copia") { _, _ ->
                c.copyToClipboard("Detta trascrizione", text)
                c.toast("Trascrizione copiata negli appunti.")
            }
            .setNeutralButton("Elimina") { _, _ ->
                CrashLog.clearTranscription()
                c.toast("Ultima trascrizione eliminata.")
                refresh()
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    // ---------- Aggiornamenti ----------

    private fun addUpdateBlock(c: Context, card: LinearLayout) {
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(18), c.dp(12), c.dp(18), c.dp(16))
        }
        box.addView(TextView(c).apply {
            text = "Stato"
            setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
            textSize = 12f
        })
        updateStatusView = TextView(c).apply {
            setTextColor(ContextCompat.getColor(c, R.color.ink))
            textSize = 15f
            setPadding(0, c.dp(2), 0, 0)
        }
        box.addView(updateStatusView)
        updateNoteView = TextView(c).apply {
            setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
            textSize = 12f
            setLineSpacing(0f, 1.15f)
            setPadding(0, c.dp(6), 0, c.dp(10))
        }
        box.addView(updateNoteView)
        updateActionButton = MaterialButton(c).apply {
            isAllCaps = false
            textSize = 14f
            typeface = ResourcesCompat.getFont(c, R.font.space_grotesk_semibold)
            setTextColor(ContextCompat.getColor(c, R.color.ink))
            backgroundTintList = ColorStateList.valueOf(c.themeColor(R.attr.dettaAccentSoft))
            cornerRadius = c.dp(14)
            insetTop = 0
            insetBottom = 0
            minHeight = c.dp(44)
            setPadding(c.dp(18), 0, c.dp(18), 0)
            setOnClickListener { onUpdateAction() }
        }
        box.addView(updateActionButton)
        card.addView(box)
    }

    private fun renderUpdate(s: UpdateManager.State) {
        val status = updateStatusView ?: return
        val note = updateNoteView ?: return
        val btn = updateActionButton ?: return
        val c = context ?: return
        val version = UpdateManager.currentVersion(c)
        val defaultNote = "Gli aggiornamenti arrivano da GitHub Releases (${UpdateManager.OWNER}/${UpdateManager.REPO}). Android chiede sempre conferma prima di installare."
        when (s) {
            UpdateManager.State.Idle -> {
                status.text = "Versione installata: $version"
                note.text = defaultNote
                btn.text = "Cerca aggiornamenti"
                btn.isEnabled = true
            }

            UpdateManager.State.Checking -> {
                status.text = "Controllo aggiornamenti…"
                note.text = defaultNote
                btn.text = "Controllo…"
                btn.isEnabled = false
            }

            UpdateManager.State.UpToDate -> {
                status.text = "Sei aggiornato (versione $version)"
                note.text = defaultNote
                btn.text = "Controlla di nuovo"
                btn.isEnabled = true
            }

            is UpdateManager.State.Available -> {
                status.text = "Nuova versione ${s.info.version} disponibile"
                note.text = if (s.info.notes.isNotBlank()) s.info.notes.take(400) else defaultNote
                btn.text = "Scarica e installa (${ModelCatalog.formatSize(s.info.sizeBytes)})"
                btn.isEnabled = true
            }

            is UpdateManager.State.Downloading -> {
                val percent = (s.progress * 100).toInt().coerceIn(0, 100)
                status.text = "Scarico la versione ${s.info.version}… $percent%"
                note.text = "${formatMB(s.downloadedBytes)} MB di ${formatMB(s.info.sizeBytes)} MB"
                btn.text = "Download in corso…"
                btn.isEnabled = false
            }

            is UpdateManager.State.Downloaded -> {
                status.text = "Versione ${s.info.version} pronta da installare"
                note.text = "Tocca «Installa aggiornamento»: Android mostrerà la richiesta di conferma."
                btn.text = "Installa aggiornamento"
                btn.isEnabled = true
            }

            is UpdateManager.State.Error -> {
                status.text = s.message
                note.text = defaultNote
                btn.text = if (UpdateManager.canRetryDownload()) "Riprova download" else "Riprova"
                btn.isEnabled = true
            }
        }
    }

    private fun onUpdateAction() {
        when (UpdateManager.state.value) {
            is UpdateManager.State.Available -> UpdateManager.download()
            is UpdateManager.State.Downloaded -> UpdateManager.install(requireActivity())
            is UpdateManager.State.Error -> if (UpdateManager.canRetryDownload()) UpdateManager.download() else UpdateManager.checkNow()
            is UpdateManager.State.Checking, is UpdateManager.State.Downloading -> Unit
            else -> UpdateManager.checkNow()
        }
    }

    private fun versionName(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "0.4.0"
    } catch (_: Exception) {
        "0.4.0"
    }

    private fun activationLabel(mode: String): String = when (mode) {
        "hold" -> "Tieni premuto"
        "toggle" -> "Tocca"
        else -> "Automatico"
    }

    private fun showLanguageDialog() {
        val c = context ?: return
        val p = c.prefs
        val labels = ModelCatalog.languages.map { it.label }.toTypedArray()
        val current = ModelCatalog.languages.indexOfFirst { it.code == p.language }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(c)
            .setTitle("Lingua della trascrizione")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                p.language = ModelCatalog.languages[which].code
                dialog.dismiss()
                DictationController.warmUp()
                refresh()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun showThemeColorDialog() {
        val c = context ?: return
        val p = c.prefs
        val container = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, c.dp(8), 0, 0)
        }
        lateinit var dialog: AlertDialog
        for (item in ThemeColors.all) {
            val selected = item.id == ThemeColors.byId(p.themeColor).id
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(c.dp(24), c.dp(10), c.dp(24), c.dp(10))
                isClickable = true
                isFocusable = true
                rowForeground(c, this)
                setOnClickListener {
                    dialog.dismiss()
                    if (item.id != ThemeColors.byId(p.themeColor).id) {
                        p.themeColor = item.id
                        // Il tema si applica in MainActivity.onCreate: ricrea l'activity
                        // restando sulla scheda Impostazioni.
                        activity?.recreate()
                    }
                }
            }
            row.addView(View(c).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(item.accent)
                }
                layoutParams = LinearLayout.LayoutParams(c.dp(24), c.dp(24))
            })
            row.addView(TextView(c).apply {
                text = item.label
                setTextColor(ContextCompat.getColor(c, R.color.ink))
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = c.dp(14)
                }
            })
            if (selected) {
                row.addView(ImageView(c).apply {
                    setImageResource(R.drawable.ic_check)
                    setColorFilter(c.themeColor(R.attr.dettaPrimary))
                    layoutParams = LinearLayout.LayoutParams(c.dp(20), c.dp(20))
                })
            }
            container.addView(row)
        }
        dialog = MaterialAlertDialogBuilder(c)
            .setTitle("Colore dell'app")
            .setView(container)
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun showActivationDialog() {
        val c = context ?: return
        val p = c.prefs
        val modes = listOf("auto", "hold", "toggle")
        val labels = arrayOf("Automatico (consigliato)", "Tieni premuto", "Tocca per avviare e fermare")
        val current = modes.indexOf(p.activationMode).coerceAtLeast(0)
        MaterialAlertDialogBuilder(c)
            .setTitle("Attivazione del microfono")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                p.activationMode = modes[which]
                dialog.dismiss()
                refresh()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun bubbleAppsLabel(mode: String, count: Int): String = when (mode) {
        "only" -> "Solo in $count app"
        "exclude" -> "Tranne $count app"
        else -> "Tutte"
    }

    private data class AppEntry(val pkg: String, val label: String)

    private fun loadLaunchableApps(c: Context): List<AppEntry> = try {
        val pm = c.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0).mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            AppEntry(pkg, ri.loadLabel(pm).toString())
        }.distinctBy { it.pkg }.sortedBy { it.label.lowercase(Locale.ITALIAN) }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun showBubbleAppsDialog() {
        val c = context ?: return
        val p = c.prefs
        val oldMode = p.bubbleAppMode
        val modes = listOf("all", "only", "exclude")
        val labels = arrayOf("Tutte le app", "Solo nelle app selezionate", "In tutte tranne quelle selezionate")
        val current = modes.indexOf(oldMode).coerceAtLeast(0)
        MaterialAlertDialogBuilder(c)
            .setTitle("App con la bolla")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                dialog.dismiss()
                val mode = modes[which]
                p.bubbleAppMode = mode
                if (mode == "all") {
                    refresh()
                } else {
                    showBubbleAppPicker(mode, oldMode)
                }
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun showBubbleAppPicker(mode: String, oldMode: String) {
        val c = context ?: return
        val p = c.prefs
        val apps = loadLaunchableApps(c)
        if (apps.isEmpty()) {
            p.bubbleAppMode = oldMode
            c.toast("Nessuna app trovata.")
            refresh()
            return
        }
        val labels = apps.map { it.label }.toTypedArray()
        val checked = BooleanArray(apps.size) { apps[it].pkg in p.bubbleApps }
        MaterialAlertDialogBuilder(c)
            .setTitle(if (mode == "only") "Bolla solo in queste app" else "Bolla in tutte tranne queste app")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Salva") { _, _ ->
                p.bubbleApps = apps.filterIndexed { i, _ -> checked[i] }.map { it.pkg }.toSet()
                refresh()
            }
            .setNegativeButton("Annulla") { _, _ ->
                p.bubbleAppMode = oldMode
                refresh()
            }
            .show()
    }

    private fun showDictionaryDialog() {
        val c = context ?: return
        val p = c.prefs
        val entries = p.dictionary
        val container = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(22), c.dp(8), c.dp(22), 0)
        }
        val input = EditText(c).apply {
            hint = "Parola o nome (es. Marco)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine(true)
            setTextColor(ContextCompat.getColor(c, R.color.ink))
            setHintTextColor(ContextCompat.getColor(c, R.color.ink_muted))
        }
        container.addView(input)
        container.addView(TextView(c).apply {
            text = "Le parole del dizionario non vengono tolte né corrette dalla pulizia del testo e restano scritte come le scrivi qui."
            setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
            textSize = 12f
            setLineSpacing(0f, 1.15f)
            setPadding(0, c.dp(6), 0, c.dp(10))
        })
        val listCol = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (entries.isEmpty()) {
            listCol.addView(TextView(c).apply {
                text = "Nessuna parola aggiunta."
                setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
                textSize = 14f
                setPadding(0, c.dp(6), 0, c.dp(6))
            })
        } else {
            for (entry in entries) {
                val row = LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, c.dp(4), 0, c.dp(4))
                }
                row.addView(TextView(c).apply {
                    text = entry
                    setTextColor(ContextCompat.getColor(c, R.color.ink))
                    textSize = 15f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(ImageView(c).apply {
                    setImageResource(R.drawable.ic_close)
                    setColorFilter(ContextCompat.getColor(c, R.color.ink_muted))
                    setPadding(c.dp(8), c.dp(8), c.dp(8), c.dp(8))
                    contentDescription = "Togli $entry"
                    setOnClickListener {
                        p.dictionary = p.dictionary.filterNot { it.equals(entry, ignoreCase = true) }
                        refresh()
                        showDictionaryDialog()
                    }
                }, LinearLayout.LayoutParams(c.dp(36), c.dp(36)))
                listCol.addView(row)
            }
        }
        val listHeight = c.dp((minOf(entries.size, 5) * 44 + 16).coerceAtLeast(48))
        val scroll = ScrollView(c).apply {
            addView(listCol)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listHeight)
            isFillViewport = true
        }
        container.addView(scroll)
        MaterialAlertDialogBuilder(c)
            .setTitle("Dizionario personale")
            .setView(container)
            .setPositiveButton("Aggiungi") { _, _ ->
                val word = input.text.toString().trim()
                if (word.isNotEmpty()) {
                    val current = p.dictionary
                    if (current.none { it.equals(word, ignoreCase = true) }) {
                        p.dictionary = current + word
                    }
                    refresh()
                }
                showDictionaryDialog()
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    // ---------- Costruttori di righe ----------

    private fun addSection(c: Context, parent: LinearLayout, title: String) {
        parent.addView(TextView(c).apply {
            text = title.uppercase()
            setTextAppearance(R.style.TextAppearance_Detta_Eyebrow)
            setPadding(c.dp(4), c.dp(18), c.dp(4), c.dp(8))
        })
    }

    private fun addCard(c: Context, parent: LinearLayout): LinearLayout {
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            clipToOutline = true
        }
        parent.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return card
    }

    private fun addDivider(c: Context, card: LinearLayout) {
        card.addView(View(c).apply {
            setBackgroundColor(ContextCompat.getColor(c, R.color.line))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                marginStart = c.dp(18)
                marginEnd = c.dp(18)
            }
        })
    }

    private fun rowForeground(c: Context, row: View) {
        val out = TypedValue()
        c.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
        row.foreground = ContextCompat.getDrawable(c, out.resourceId)
    }

    private fun addSwitchRow(
        c: Context,
        card: LinearLayout,
        title: String,
        subtitle: String?,
        checked: Boolean,
        enabled: Boolean = true,
        onChange: (Boolean) -> Unit,
    ) {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(18), c.dp(10), c.dp(14), c.dp(10))
            alpha = if (enabled) 1f else 0.5f
        }
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(c).apply {
            text = title
            setTextColor(ContextCompat.getColor(c, R.color.ink))
            textSize = 15f
            setTypeface(ResourcesCompat.getFont(c, R.font.space_grotesk_semibold), Typeface.NORMAL)
        })
        if (subtitle != null) {
            col.addView(TextView(c).apply {
                text = subtitle
                setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
                textSize = 12f
                setLineSpacing(0f, 1.15f)
            })
        }
        row.addView(col)
        val sw = MaterialSwitch(c).apply {
            isChecked = checked
            isEnabled = enabled
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }
        row.addView(
            sw,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = c.dp(14) },
        )
        card.addView(row)
    }

    private fun addValueRow(
        c: Context,
        card: LinearLayout,
        title: String,
        value: String,
        subtitle: String? = null,
        enabled: Boolean = true,
        valueOk: Boolean? = null,
        onClick: () -> Unit,
    ) {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(18), c.dp(13), c.dp(12), c.dp(13))
            alpha = if (enabled) 1f else 0.55f
            if (enabled) {
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
                rowForeground(c, this)
            }
        }
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(c).apply {
            text = title
            setTextColor(ContextCompat.getColor(c, R.color.ink))
            textSize = 15f
        })
        if (subtitle != null) {
            col.addView(TextView(c).apply {
                text = subtitle
                setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
                textSize = 12f
                setLineSpacing(0f, 1.15f)
                setPadding(0, c.dp(2), 0, 0)
            })
        }
        row.addView(col)
        val valueMaxWidth = minOf(c.dp(160), (c.resources.displayMetrics.widthPixels * 0.42f).toInt())
        row.addView(TextView(c).apply {
            text = value
            textSize = 13f
            gravity = Gravity.END
            maxWidth = valueMaxWidth
            setLineSpacing(0f, 1.15f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = c.dp(12) }
            setTextColor(
                ContextCompat.getColor(
                    c,
                    when (valueOk) {
                        true -> R.color.success
                        false -> R.color.warning
                        null -> R.color.ink_muted
                    },
                ),
            )
            setTypeface(ResourcesCompat.getFont(c, R.font.space_grotesk_medium), Typeface.NORMAL)
        })
        if (enabled) {
            row.addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_chevron_right)
                setColorFilter(ContextCompat.getColor(c, R.color.ink_muted))
                layoutParams = LinearLayout.LayoutParams(c.dp(18), c.dp(18)).apply { marginStart = c.dp(6) }
            })
        }
        card.addView(row)
    }

    companion object {
        const val PRIVACY_URL = "https://github.com/truesformis/detta/blob/main/docs/PRIVACY-POLICY.md"
    }
}
