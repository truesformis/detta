package com.detta.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.detta.app.data.HistoryItem
import com.detta.app.databinding.ItemHistoryBinding
import com.detta.app.util.formatDuration
import com.detta.app.util.formatTimestamp

class HistoryAdapter(
    private val onCopy: (HistoryItem) -> Unit,
    private val onDelete: (HistoryItem) -> Unit,
) : RecyclerView.Adapter<HistoryAdapter.VH>() {

    private var items: List<HistoryItem> = emptyList()

    init {
        setHasStableIds(true)
    }

    fun submit(newItems: List<HistoryItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemId(position: Int): Long = items[position].id

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemHistoryBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val b = holder.binding
        b.historyText.text = item.text
        b.historyMeta.text = "${formatTimestamp(item.timestamp)} · ${item.modelName} · ${formatDuration(item.durationMs)}"
        b.copyHistoryButton.setOnClickListener { onCopy(item) }
        b.deleteHistoryButton.setOnClickListener { onDelete(item) }
    }
}
