package com.detta.app.ui

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.detta.app.R
import com.detta.app.Refreshable
import com.detta.app.data.HistoryItem
import com.detta.app.data.HistoryStore
import com.detta.app.databinding.FragmentHistoryBinding
import com.detta.app.util.copyToClipboard
import com.detta.app.util.setVisible
import com.detta.app.util.toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class HistoryFragment : Fragment(R.layout.fragment_history), Refreshable {

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!
    private lateinit var adapter: HistoryAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentHistoryBinding.bind(view)
        adapter = HistoryAdapter(
            onCopy = { item ->
                requireContext().copyToClipboard("Detta", item.text)
                requireContext().toast("Copiato negli appunti.")
            },
            onDelete = { HistoryStore.delete(it.id) },
        )
        binding.historyList.layoutManager = LinearLayoutManager(requireContext())
        binding.historyList.adapter = adapter
        binding.historyList.itemAnimator = null
        binding.clearButton.setOnClickListener { confirmClear() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                HistoryStore.items.collect { render(it) }
            }
        }
        render(HistoryStore.items.value)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun refresh() {
        if (_binding != null) render(HistoryStore.items.value)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun render(items: List<HistoryItem>) {
        val b = _binding ?: return
        adapter.submit(items)
        b.historyCount.text = when (items.size) {
            0 -> "Nessuna trascrizione salvata"
            1 -> "1 trascrizione salvata sul telefono"
            else -> "${items.size} trascrizioni salvate sul telefono"
        }
        b.emptyState.setVisible(items.isEmpty())
        b.historyList.setVisible(items.isNotEmpty())
        b.clearButton.isEnabled = items.isNotEmpty()
        b.clearButton.alpha = if (items.isNotEmpty()) 1f else 0.4f
    }

    private fun confirmClear() {
        if (HistoryStore.items.value.isEmpty()) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Svuotare la cronologia?")
            .setMessage("Tutte le trascrizioni salvate verranno eliminate dal telefono.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Svuota") { _, _ -> HistoryStore.clear() }
            .show()
    }
}
