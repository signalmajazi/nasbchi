package com.noqte.installer.ui

import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.noqte.installer.R
import com.noqte.installer.data.CacheEntry
import com.noqte.installer.databinding.ItemApkBinding
import com.noqte.installer.util.formatBytes
import java.io.File

class ApkAdapter(
    private val onInstall: (CacheEntry) -> Unit,
    private val onDelete: (CacheEntry) -> Unit
) : ListAdapter<CacheEntry, ApkAdapter.Holder>(DIFF) {

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<CacheEntry>() {
            override fun areItemsTheSame(a: CacheEntry, b: CacheEntry): Boolean = a.key == b.key
            override fun areContentsTheSame(a: CacheEntry, b: CacheEntry): Boolean = a == b
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemApkBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemApkBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: CacheEntry) {
            val context = binding.root.context
            binding.tvTitle.text = entry.label
            binding.tvSubtitle.text = entry.packageName

            val version = entry.versionName?.takeIf { it.isNotBlank() }
                ?: "v${entry.versionCode}"
            val parts = mutableListOf<String>()
            parts += context.getString(R.string.meta_version, version)
            parts += formatBytes(entry.sizeBytes)
            if (entry.isSplit) {
                parts += context.getString(R.string.meta_splits, entry.splitFiles.size)
            }
            binding.tvMeta.text = parts.joinToString("  •  ")

            binding.icon.setImageResource(R.drawable.ic_app_placeholder)
            val iconPath = entry.iconPath
            if (iconPath != null) {
                val file = File(iconPath)
                if (file.exists()) {
                    val bitmap = BitmapFactory.decodeFile(iconPath)
                    if (bitmap != null) binding.icon.setImageBitmap(bitmap)
                }
            }

            binding.btnInstall.setOnClickListener { onInstall(entry) }
            binding.btnDelete.setOnClickListener { onDelete(entry) }
        }
    }
}
