package com.detta.app.ui

import android.Manifest
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.detta.app.R
import com.detta.app.Refreshable
import com.detta.app.asr.ModelRepository
import com.detta.app.data.HistoryItem
import com.detta.app.data.HistoryStore
import com.detta.app.data.prefs
import com.detta.app.databinding.FragmentHomeBinding
import com.detta.app.util.Permissions
import com.detta.app.util.dp
import com.detta.app.util.setVisible
import com.detta.app.util.themeColor
import kotlinx.coroutines.launch
import java.util.Locale

class HomeFragment : Fragment(R.layout.fragment_home), Refreshable {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private val ctx: Context get() = requireContext()

    var onOpenModels: (() -> Unit)? = null
    var onOpenHistory: (() -> Unit)? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshChecklist() }

    private data class CheckItem(
        val icon: Int,
        val title: String,
        val subtitle: String,
        val action: String,
        val onClick: () -> Unit,
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentHomeBinding.bind(view)
        binding.statsHistoryLink.setOnClickListener { onOpenHistory?.invoke() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { HistoryStore.items.collect { renderStats(it) } }
                launch { ModelRepository.downloads.collect { refreshChecklist() } }
            }
        }

        renderStats(HistoryStore.items.value)
        refreshChecklist()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun refresh() {
        if (_binding == null) return
        renderStats(HistoryStore.items.value)
        refreshChecklist()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    // ---------------------------------------------------------------- statistiche

    private fun renderStats(items: List<HistoryItem>) {
        val b = _binding ?: return
        var words = 0L
        var durationMs = 0L
        for (item in items) {
            words += countWords(item.text)
            durationMs += item.durationMs.coerceAtLeast(0L)
        }
        val count = items.size.toLong()
        b.statWords.text = formatCount(words)
        b.statCount.text = formatCount(count)
        b.statDuration.text = formatTotalDuration(durationMs)
        b.statAvg.text = if (count > 0) formatCount((words + count / 2) / count) else "—"
        b.statsHint.text = if (items.isEmpty()) {
            "Ancora nessuna dettatura: usa la bolla nelle tue app e qui vedrai i tuoi numeri."
        } else {
            "Si aggiornano a ogni dettatura. I dati restano sul telefono."
        }
    }

    private fun countWords(text: String): Long =
        text.split(' ', '\n', '\t', '\r')
            .count { token -> token.any { it.isLetterOrDigit() } }
            .toLong()

    private fun formatCount(value: Long): String = String.format(Locale.ITALY, "%,d", value)

    private fun formatTotalDuration(ms: Long): String {
        val totalSec = ms / 1000L
        if (totalSec <= 0L) return "0 s"
        if (totalSec < 60L) return "$totalSec s"
        val totalMin = totalSec / 60L
        if (totalMin < 60L) {
            val sec = totalSec % 60L
            return if (sec == 0L) "$totalMin min" else "$totalMin min $sec s"
        }
        val hours = totalMin / 60L
        val min = totalMin % 60L
        return if (min == 0L) "$hours h" else "$hours h $min min"
    }

    // ---------------------------------------------------------------- checklist

    private fun refreshChecklist() {
        val b = _binding ?: return
        val c = ctx
        val accEnabled = Permissions.isAccessibilityEnabled(c)

        val items = ArrayList<CheckItem>()
        if (!Permissions.hasMic(c)) {
            items.add(CheckItem(R.drawable.ic_mic, "Microfono", "Serve per registrare la tua voce.", "Consenti") { micPermission.launch(Manifest.permission.RECORD_AUDIO) })
        }
        if (!Permissions.hasOverlay(c)) {
            items.add(CheckItem(R.drawable.ic_bubble, "Sovrapposizione", "Serve per mostrare la bolla sopra le altre app.", "Attiva") { Permissions.openOverlaySettings(c) })
        }
        if (!accEnabled) {
            items.add(CheckItem(R.drawable.ic_accessibility, "Accessibilità", "Serve per inserire il testo nel campo attivo.", "Attiva") { AccessibilityConsent.request(c) })
        }
        if (!ModelRepository.isInstalled(c.prefs.selectedModel)) {
            items.add(CheckItem(R.drawable.ic_download, "Modello vocale", "Scarica un modello per iniziare a dettare.", "Scegli") { onOpenModels?.invoke() })
        }

        b.checklistContainer.removeAllViews()
        if (items.isEmpty()) {
            b.checklistContainer.setVisible(false)
            return
        }
        b.checklistContainer.setVisible(true)
        b.checklistContainer.addView(TextView(c).apply {
            setTextAppearance(R.style.TextAppearance_Detta_Eyebrow)
            text = "PER INIZIARE"
        })
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            clipToOutline = true
        }
        b.checklistContainer.addView(
            card,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = c.dp(10)
            },
        )
        items.forEachIndexed { index, item ->
            if (index > 0) card.addView(divider(c))
            card.addView(checkRow(c, item))
        }
    }

    private fun divider(c: Context): View = View(c).apply {
        setBackgroundColor(ContextCompat.getColor(c, R.color.line))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
            marginStart = c.dp(18)
            marginEnd = c.dp(18)
        }
    }

    private fun checkRow(c: Context, item: CheckItem): View {
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(c.dp(16), c.dp(12), c.dp(12), c.dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { item.onClick() }
            val out = TypedValue()
            c.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
            foreground = ContextCompat.getDrawable(c, out.resourceId)
        }
        row.addView(ImageView(c).apply {
            setImageResource(item.icon)
            setColorFilter(ContextCompat.getColor(c, R.color.ink_muted))
            layoutParams = LinearLayout.LayoutParams(c.dp(22), c.dp(22))
        })
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = c.dp(14) }
        }
        col.addView(TextView(c).apply {
            text = item.title
            setTextColor(ContextCompat.getColor(c, R.color.ink))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        })
        col.addView(TextView(c).apply {
            text = item.subtitle
            setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
            textSize = 12f
        })
        row.addView(col)
        row.addView(TextView(c).apply {
            text = item.action
            setTextColor(c.themeColor(R.attr.dettaPrimary))
            textSize = 13f
            typeface = ResourcesCompat.getFont(c, R.font.space_grotesk_semibold)
            setPadding(c.dp(8), c.dp(6), c.dp(4), c.dp(6))
        })
        return row
    }
}
