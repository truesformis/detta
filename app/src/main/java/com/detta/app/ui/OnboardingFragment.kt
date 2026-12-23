package com.detta.app.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.detta.app.R
import com.detta.app.asr.DownloadState
import com.detta.app.asr.DownloadStatus
import com.detta.app.asr.ModelCatalog
import com.detta.app.asr.ModelRepository
import com.detta.app.data.prefs
import com.detta.app.databinding.FragmentOnboardingBinding
import com.detta.app.service.DictationController
import com.detta.app.service.FloatingBubbleService
import com.detta.app.service.ModelDownloadService
import com.detta.app.util.Permissions
import com.detta.app.util.dp
import com.detta.app.util.formatMB
import com.detta.app.util.setVisible
import com.detta.app.util.themeColor
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.launch

class OnboardingFragment : Fragment(R.layout.fragment_onboarding) {

    interface Listener {
        fun onOnboardingFinished(goToModels: Boolean)
    }

    private var _binding: FragmentOnboardingBinding? = null
    private val binding get() = _binding!!

    var listener: Listener? = null
    private var step = 0

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentOnboardingBinding.bind(view)

        binding.permMicButton.setOnClickListener { micPermission.launch(Manifest.permission.RECORD_AUDIO) }
        binding.permOverlayButton.setOnClickListener { Permissions.openOverlaySettings(requireContext()) }
        binding.permAccessibilityButton.setOnClickListener { AccessibilityConsent.request(requireContext()) }
        binding.permNotificationButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setupModelCard(
            "parakeet-v3",
            binding.onboardParakeetCard,
            binding.onboardParakeetButton,
            binding.onboardParakeetProgressGroup,
            binding.onboardParakeetProgress,
            binding.onboardParakeetProgressText,
        )
        setupModelCard(
            "whisper-base",
            binding.onboardWhisperCard,
            binding.onboardWhisperButton,
            binding.onboardWhisperProgressGroup,
            binding.onboardWhisperProgress,
            binding.onboardWhisperProgressText,
        )

        binding.onboardingPrimary.setOnClickListener { onPrimary() }
        binding.onboardingSecondary.setOnClickListener { finish(goToModels = true) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                ModelRepository.downloads.collect { render() }
            }
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    /** Torna allo step precedente. false se siamo al primo step. */
    fun onBackPressed(): Boolean {
        if (step == 0) return false
        step -= 1
        render()
        scrollTop()
        return true
    }

    private fun setupModelCard(
        modelId: String,
        card: MaterialCardView,
        button: Button,
        progressGroup: View,
        progress: LinearProgressIndicator,
        progressText: TextView,
    ) {
        card.setOnClickListener {
            val p = requireContext().prefs
            if (ModelRepository.isInstalled(modelId) && p.selectedModel != modelId) {
                p.selectedModel = modelId
                DictationController.warmUp()
                render()
            }
        }
        button.setOnClickListener {
            val c = requireContext()
            val p = c.prefs
            val state = ModelRepository.downloads.value[modelId]
            when {
                state != null && state.status == DownloadStatus.DOWNLOADING -> ModelDownloadService.cancel(c, modelId)
                ModelRepository.isInstalled(modelId) -> {
                    if (p.selectedModel != modelId) {
                        p.selectedModel = modelId
                        DictationController.warmUp()
                    }
                    render()
                }
                else -> ModelDownloadService.start(c, modelId)
            }
        }
    }

    private fun render() {
        val b = _binding ?: return
        val c = context ?: return

        b.stepLabel.text = "${step + 1} di 3"
        b.stepWelcome.setVisible(step == 0)
        b.stepPermissions.setVisible(step == 1)
        b.stepModel.setVisible(step == 2)

        // Permessi
        bindPermButton(b.permMicButton, Permissions.hasMic(c), "Consenti")
        bindPermButton(b.permOverlayButton, Permissions.hasOverlay(c), "Apri")
        bindPermButton(b.permAccessibilityButton, Permissions.isAccessibilityEnabled(c), "Apri")
        b.permNotificationCard.setVisible(Build.VERSION.SDK_INT >= 33)
        bindPermButton(b.permNotificationButton, Permissions.hasNotifications(c), "Consenti")

        // Modelli
        val downloads = ModelRepository.downloads.value
        val selected = c.prefs.selectedModel
        renderModel("parakeet-v3", downloads, selected, b.onboardParakeetCard, b.onboardParakeetButton, b.onboardParakeetProgressGroup, b.onboardParakeetProgress, b.onboardParakeetProgressText)
        renderModel("whisper-base", downloads, selected, b.onboardWhisperCard, b.onboardWhisperButton, b.onboardWhisperProgressGroup, b.onboardWhisperProgress, b.onboardWhisperProgressText)

        val installed = ModelRepository.installedModels()
        val anyInstalled = installed.isNotEmpty()
        val errorState = downloads.values.firstOrNull { it.status == DownloadStatus.ERROR }
        if (errorState != null) {
            b.onboardErrorText.setVisible(true)
            b.onboardErrorText.text = "Download non riuscito: ${errorState.error ?: "errore di rete"}. Controlla la connessione e riprova."
        } else {
            b.onboardErrorText.setVisible(false)
        }

        // Pulsanti in basso
        when (step) {
            0, 1 -> {
                b.onboardingPrimary.text = "Continua"
                b.onboardingPrimary.isEnabled = true
                b.onboardingSecondary.setVisible(false)
            }
            else -> {
                b.onboardingPrimary.text = if (anyInstalled) "Inizia a dettare" else "Scarica un modello per iniziare"
                b.onboardingPrimary.isEnabled = anyInstalled
                b.onboardingSecondary.setVisible(true)
                b.onboardingSecondary.text = if (anyInstalled) "Aggiungi altri modelli più tardi" else "Scegli più tardi nella scheda Modelli"
            }
        }
    }

    private fun bindPermButton(button: Button, ok: Boolean, actionLabel: String) {
        button.text = if (ok) "Fatto ✓" else actionLabel
        button.isEnabled = !ok
        button.alpha = if (ok) 0.7f else 1f
    }

    private fun renderModel(
        modelId: String,
        downloads: Map<String, DownloadState>,
        selectedId: String,
        card: MaterialCardView,
        button: Button,
        progressGroup: View,
        progress: LinearProgressIndicator,
        progressText: TextView,
    ) {
        val c = context ?: return
        val model = ModelCatalog.byId(modelId) ?: return
        val installed = ModelRepository.isInstalled(modelId)
        val state = downloads[modelId]
        if (state != null && state.status == DownloadStatus.DOWNLOADING) {
            progressGroup.setVisible(true)
            val percent = (state.progress * 100).toInt().coerceIn(0, 100)
            progress.setProgressCompat(percent, true)
            progressText.text = "Scarico ${formatMB(state.downloadedBytes)} MB di ${formatMB(state.totalBytes)} MB · $percent%"
            button.text = "Annulla download"
            button.isEnabled = true
        } else {
            progressGroup.setVisible(false)
            when {
                installed -> {
                    val isSelected = selectedId == modelId
                    button.text = if (isSelected) "In uso ✓" else "Usa questo modello"
                    button.isEnabled = !isSelected
                }
                state != null && state.status == DownloadStatus.ERROR -> {
                    button.text = "Riprova · ${model.sizeLabel}"
                    button.isEnabled = true
                }
                else -> {
                    button.text = "Scarica · ${model.sizeLabel}"
                    button.isEnabled = true
                }
            }
        }
        val highlight = installed && selectedId == modelId
        card.strokeWidth = c.dp(if (highlight) 2 else 1)
        card.strokeColor = if (highlight) c.themeColor(R.attr.dettaAccent) else ContextCompat.getColor(c, R.color.line)
    }

    private fun onPrimary() {
        when (step) {
            0 -> {
                step = 1
                render()
                scrollTop()
            }
            1 -> {
                step = 2
                render()
                scrollTop()
            }
            else -> finish(goToModels = false)
        }
    }

    private fun scrollTop() {
        val b = _binding ?: return
        b.onboardingScroll.post { b.onboardingScroll.scrollTo(0, 0) }
    }

    private fun finish(goToModels: Boolean) {
        val c = requireContext()
        val p = c.prefs
        p.onboardingDone = true
        if (!ModelRepository.isInstalled(p.selectedModel)) {
            val installed = ModelRepository.installedModels()
            val preferred = installed.firstOrNull { it.id == "parakeet-v3" } ?: installed.firstOrNull()
            if (preferred != null) p.selectedModel = preferred.id
        }
        DictationController.warmUp()
        if (Permissions.hasOverlay(c)) FloatingBubbleService.start(c)
        listener?.onOnboardingFinished(goToModels)
    }
}
