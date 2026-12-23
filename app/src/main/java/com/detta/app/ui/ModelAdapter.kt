package com.detta.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.detta.app.R
import com.detta.app.asr.AsrModel
import com.detta.app.asr.DownloadState
import com.detta.app.asr.DownloadStatus
import com.detta.app.databinding.ItemModelBinding
import com.detta.app.util.dp
import com.detta.app.util.formatMB
import com.detta.app.util.setVisible
import com.detta.app.util.themeColor

data class ModelItem(
    val model: AsrModel,
    val installed: Boolean,
    val selected: Boolean,
    val download: DownloadState?,
)

class ModelAdapter(
    private val onDownload: (AsrModel) -> Unit,
    private val onCancel: (AsrModel) -> Unit,
    private val onUse: (AsrModel) -> Unit,
    private val onDelete: (AsrModel) -> Unit,
) : RecyclerView.Adapter<ModelAdapter.VH>() {

    private var items: List<ModelItem> = emptyList()

    init {
        setHasStableIds(true)
    }

    fun submit(newItems: List<ModelItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemId(position: Int): Long = items[position].model.id.hashCode().toLong()

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemModelBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemModelBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val m = item.model
        val b = holder.binding
        val c = b.root.context

        b.modelName.text = m.name
        b.modelBadge.setVisible(m.recommended)
        b.modelVendor.text = m.vendor
        b.modelDescription.text = m.description
        b.chipSize.text = m.sizeLabel
        b.chipSpeed.text = m.speedLabel
        b.chipAccuracy.text = m.accuracyLabel

        val selected = item.selected && item.installed
        b.modelCard.strokeColor = if (selected) c.themeColor(R.attr.dettaAccent) else ContextCompat.getColor(c, R.color.line)
        b.modelCard.strokeWidth = c.dp(if (selected) 2 else 1)

        val dl = item.download
        when {
            dl != null && dl.status == DownloadStatus.DOWNLOADING -> {
                b.progressGroup.setVisible(true)
                b.errorText.setVisible(false)
                b.downloadRow.setVisible(false)
                b.installedRow.setVisible(false)
                val percent = (dl.progress * 100).toInt().coerceIn(0, 100)
                b.downloadProgress.setProgressCompat(percent, true)
                b.progressText.text = "Scarica ${formatMB(dl.downloadedBytes)} MB di ${formatMB(dl.totalBytes)} MB · $percent%"
                b.cancelDownloadButton.setOnClickListener { onCancel(m) }
            }

            dl != null && dl.status == DownloadStatus.ERROR -> {
                b.progressGroup.setVisible(false)
                b.installedRow.setVisible(false)
                b.downloadRow.setVisible(true)
                b.errorText.setVisible(true)
                b.errorText.text = "Download non riuscito: ${dl.error ?: "errore di rete"}"
                b.downloadButton.text = "Riprova · ${m.sizeLabel}"
                b.downloadButton.setOnClickListener { onDownload(m) }
            }

            item.installed -> {
                b.progressGroup.setVisible(false)
                b.errorText.setVisible(false)
                b.downloadRow.setVisible(false)
                b.installedRow.setVisible(true)
                b.selectedLabel.setVisible(selected)
                b.useButton.setVisible(!selected)
                b.useButton.setOnClickListener { onUse(m) }
                b.deleteButton.setOnClickListener { onDelete(m) }
            }

            else -> {
                b.progressGroup.setVisible(false)
                b.errorText.setVisible(false)
                b.installedRow.setVisible(false)
                b.downloadRow.setVisible(true)
                b.downloadButton.text = "Scarica · ${m.sizeLabel}"
                b.downloadButton.setOnClickListener { onDownload(m) }
            }
        }
    }
}
