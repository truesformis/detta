package com.detta.app.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.detta.app.R
import com.detta.app.Refreshable
import com.detta.app.asr.AsrModel
import com.detta.app.asr.ModelCatalog
import com.detta.app.asr.ModelRepository
import com.detta.app.data.prefs
import com.detta.app.databinding.FragmentModelsBinding
import com.detta.app.service.DictationController
import com.detta.app.service.ModelDownloadService
import com.detta.app.util.Permissions
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class ModelsFragment : Fragment(R.layout.fragment_models), Refreshable {

    private var _binding: FragmentModelsBinding? = null
    private val binding get() = _binding!!
    private lateinit var adapter: ModelAdapter
    private var pendingDownloadId: String? = null

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingDownloadId?.let { startDownload(it) }
        pendingDownloadId = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentModelsBinding.bind(view)
        adapter = ModelAdapter(
            onDownload = { requestDownload(it) },
            onCancel = { ModelDownloadService.cancel(requireContext(), it.id) },
            onUse = { useModel(it) },
            onDelete = { confirmDelete(it) },
        )
        binding.modelsList.layoutManager = LinearLayoutManager(requireContext())
        binding.modelsList.adapter = adapter
        binding.modelsList.itemAnimator = null

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                ModelRepository.downloads.collect { refresh() }
            }
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun refresh() {
        val b = _binding ?: return
        val c = context ?: return
        val selected = c.prefs.selectedModel
        val downloads = ModelRepository.downloads.value
        adapter.submit(
            ModelCatalog.models.map { model ->
                ModelItem(
                    model = model,
                    installed = ModelRepository.isInstalled(model.id),
                    selected = model.id == selected,
                    download = downloads[model.id],
                )
            },
        )
        b.storageText.text = "Spazio occupato: ${ModelCatalog.formatSize(ModelRepository.installedBytes())} · I modelli arrivano da Hugging Face"
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun requestDownload(model: AsrModel) {
        val c = requireContext()
        if (!Permissions.hasNotifications(c) && Build.VERSION.SDK_INT >= 33) {
            pendingDownloadId = model.id
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startDownload(model.id)
        }
    }

    private fun startDownload(modelId: String) {
        if (ModelRepository.isInstalled(modelId)) return
        ModelDownloadService.start(requireContext(), modelId)
    }

    private fun useModel(model: AsrModel) {
        val c = requireContext()
        c.prefs.selectedModel = model.id
        DictationController.warmUp()
        refresh()
    }

    private fun confirmDelete(model: AsrModel) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Eliminare ${model.name}?")
            .setMessage("Il modello verrà rimosso dal telefono. Potrai scaricarlo di nuovo.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Elimina") { _, _ -> deleteModel(model) }
            .show()
    }

    private fun deleteModel(model: AsrModel) {
        val c = requireContext()
        val wasSelected = c.prefs.selectedModel == model.id
        ModelDownloadService.cancel(c, model.id)
        ModelRepository.delete(model.id)
        if (wasSelected) {
            DictationController.unloadModel()
            val fallback = ModelRepository.installedModels().firstOrNull()
            if (fallback != null) {
                c.prefs.selectedModel = fallback.id
                DictationController.warmUp()
            }
        }
        refresh()
    }
}
