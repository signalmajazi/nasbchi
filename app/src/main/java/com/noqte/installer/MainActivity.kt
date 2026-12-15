package com.noqte.installer

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.noqte.installer.data.ApkCache
import com.noqte.installer.data.ApkImporter
import com.noqte.installer.data.CacheEntry
import com.noqte.installer.databinding.ActivityMainBinding
import com.noqte.installer.install.ApkInstaller
import com.noqte.installer.install.InstallEvent
import com.noqte.installer.install.InstallEvents
import com.noqte.installer.ui.ApkAdapter
import com.noqte.installer.util.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    companion object {
        private const val KEY_AUTO_INSTALL = "auto_install"
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var cache: ApkCache
    private lateinit var adapter: ApkAdapter

    private var pendingInstallKey: String? = null
    private var busy = false

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    private val picker =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (!uris.isNullOrEmpty()) importAll(uris)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        cache = ApkCache(applicationContext)

        adapter = ApkAdapter(
            onInstall = { entry -> requestInstall(entry) },
            onDelete = { entry -> confirmDelete(entry) }
        )
        binding.recycler.layoutManager = LinearLayoutManager(this)
        binding.recycler.adapter = adapter

        binding.btnAdd.setOnClickListener { picker.launch(arrayOf("*/*")) }
        binding.btnClear.setOnClickListener { confirmClearCache() }

        binding.swAuto.isChecked = prefs.getBoolean(KEY_AUTO_INSTALL, true)
        binding.swAuto.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(KEY_AUTO_INSTALL, checked).apply()
        }

        lifecycleScope.launch {
            InstallEvents.events.collect { event -> onInstallEvent(event) }
        }

        refreshList()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val key = pendingInstallKey ?: return
        if (ApkInstaller.canRequestInstalls(this)) {
            pendingInstallKey = null
            cache.get(key)?.let { requestInstall(it) }
        }
    }

    // ---------------------------------------------------------------- intent

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { importAll(listOf(it)) }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val uri: Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM)
                if (uri != null) importAll(listOf(uri))
            }
        }
    }

    // ---------------------------------------------------------------- import

    private fun importAll(uris: List<Uri>) {
        if (busy) {
            toast(getString(R.string.err_busy))
            return
        }
        busy = true
        binding.btnAdd.isEnabled = false

        lifecycleScope.launch {
            var lastImported: CacheEntry? = null
            var failures = 0

            for (uri in uris) {
                showStatus(getString(R.string.status_reading), null)
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        ApkImporter(applicationContext, cache).import(uri) { progress ->
                            runOnUiThread { renderProgress(progress) }
                        }
                    }
                }
                result
                    .onSuccess { lastImported = it }
                    .onFailure { failures++; toast(getString(R.string.err_import, it.message ?: "")) }
            }

            busy = false
            binding.btnAdd.isEnabled = true
            hideStatus()
            refreshList()

            val entry = lastImported
            if (entry != null && binding.swAuto.isChecked) {
                requestInstall(entry)
            } else if (failures == 0 && entry == null) {
                toast(getString(R.string.err_no_file))
            }
        }
    }

    private fun renderProgress(progress: ApkImporter.Progress) {
        when (progress.stage) {
            ApkImporter.Stage.COPYING -> showStatus(
                getString(R.string.status_copying, progress.percent),
                progress.percent
            )

            ApkImporter.Stage.EXTRACTING -> showStatus(
                getString(R.string.status_extracting, progress.percent),
                progress.percent
            )

            ApkImporter.Stage.INSPECTING -> showStatus(
                getString(R.string.status_reading),
                null
            )
        }
    }

    // ---------------------------------------------------------------- install

    private fun requestInstall(entry: CacheEntry) {
        val files = cache.apkFiles(entry)
        if (files.isEmpty()) {
            toast(getString(R.string.err_files_missing))
            cache.remove(entry.key)
            refreshList()
            return
        }

        if (!ApkInstaller.canRequestInstalls(this)) {
            pendingInstallKey = entry.key
            showUnknownSourcesDialog()
            return
        }

        startInstall(entry, files)
    }

    private fun startInstall(entry: CacheEntry, files: List<File>) {
        try {
            ApkInstaller.install(this, files)
            cache.touch(entry.key)
            showStatus(getString(R.string.status_installing, entry.label), null)
        } catch (t: Throwable) {
            hideStatus()
            toast(getString(R.string.err_install_start, t.message ?: ""))
        }
    }

    private fun onInstallEvent(event: InstallEvent) {
        when (event) {
            is InstallEvent.Pending -> showStatus(getString(R.string.status_waiting), null)
            is InstallEvent.Success -> {
                hideStatus()
                toast(getString(R.string.msg_installed))
                refreshList()
            }

            is InstallEvent.Failure -> {
                hideStatus()
                toast(getString(R.string.msg_install_failed, event.message ?: ""))
            }
        }
    }

    private fun showUnknownSourcesDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_unknown_title)
            .setMessage(R.string.dialog_unknown_message)
            .setPositiveButton(R.string.dialog_unknown_open) { _, _ -> openUnknownSourcesSettings() }
            .setNegativeButton(R.string.cancel) { _, _ -> pendingInstallKey = null }
            .show()
    }

    private fun openUnknownSourcesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val appIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            )
            try {
                startActivity(appIntent)
                return
            } catch (_: Throwable) {
                // بعضی گوشی‌ها این اکشن را با package نمی‌پذیرند
            }
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
            }
        }
    }

    // ---------------------------------------------------------------- cache

    private fun confirmDelete(entry: CacheEntry) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_title)
            .setMessage(getString(R.string.delete_message, entry.label))
            .setPositiveButton(R.string.yes) { _, _ ->
                cache.remove(entry.key)
                refreshList()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmClearCache() {
        if (cache.all().isEmpty()) {
            toast(getString(R.string.empty_short))
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.clear_cache_title)
            .setMessage(R.string.clear_cache_message)
            .setPositiveButton(R.string.yes) { _, _ ->
                cache.clear()
                refreshList()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ---------------------------------------------------------------- ui

    private fun refreshList() {
        val list = cache.all()
        adapter.submitList(list)
        binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        binding.tvSummary.text = if (list.isEmpty()) {
            getString(R.string.summary_placeholder)
        } else {
            getString(R.string.summary, list.size, formatBytes(cache.totalSize()))
        }
        binding.btnClear.isEnabled = list.isNotEmpty()
    }

    private fun showStatus(text: String, percent: Int?) {
        binding.statusBox.visibility = View.VISIBLE
        binding.tvStatus.text = text
        if (percent == null) {
            binding.progressBar.isIndeterminate = true
        } else {
            binding.progressBar.isIndeterminate = false
            binding.progressBar.progress = percent.coerceIn(0, 100)
        }
    }

    private fun hideStatus() {
        binding.statusBox.visibility = View.GONE
        binding.progressBar.isIndeterminate = true
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
