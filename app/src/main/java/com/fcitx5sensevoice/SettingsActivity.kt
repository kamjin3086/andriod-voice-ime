package com.fcitx5sensevoice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

class SettingsActivity : AppCompatActivity() {
    private val settingsStore by lazy { AppSettings(this) }
    private lateinit var uiLanguageSpinner: Spinner
    private lateinit var uiThemeSpinner: Spinner
    private lateinit var hotwordsField: EditText
    private lateinit var endpointSilenceSpinner: Spinner
    private lateinit var modelResidencySpinner: Spinner
    private lateinit var imeStatus: TextView
    private lateinit var permissionStatus: TextView
    private lateinit var permissionAction: Button
    private lateinit var imeStatusIcon: ImageView
    private lateinit var permissionStatusIcon: ImageView
    private val microphonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { renderPermissionState() }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Process-wide default: a fresh process starts in MODE_NIGHT_UNSPECIFIED, so every activity sets it.
        AppCompatDelegate.setDefaultNightMode(settingsStore.loadUiTheme().appCompatMode)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        configureEdgeToEdge(findViewById(R.id.settings_scroll))
        bindViews()
        populateSpinners()
        showSettings(settingsStore.loadStreamingAsr())
        showModelResidency(settingsStore.loadModelResidency())
        findViewById<Button>(R.id.reset_defaults).setOnClickListener {
            showSettings(StreamingAsrSettings())
            applyModelResidency(ModelResidency.DEFAULT)
            showModelResidency(ModelResidency.DEFAULT)
            applyUiPreferences(UiLanguage.SYSTEM, UiTheme.SYSTEM)
        }
        permissionAction.setOnClickListener { requestMicrophonePermission() }
        findViewById<Button>(R.id.open_ime_settings).setOnClickListener { openInputMethodSettings() }
        bindAboutAndLegal()
        findViewById<View>(R.id.settings_back).setOnClickListener { finish() }

        if (
            savedInstanceState == null &&
            intent.getBooleanExtra(EXTRA_REQUEST_MICROPHONE_PERMISSION, false) &&
            !hasPermission()
        ) {
            requestMicrophonePermission()
        }
    }

    override fun onResume() {
        super.onResume()
        renderImeState()
        renderPermissionState()
    }

    override fun onPause() {
        settingsStore.saveStreamingAsr(readSettings())
        super.onPause()
    }

    private fun bindViews() {
        uiLanguageSpinner = findViewById(R.id.ui_language)
        uiThemeSpinner = findViewById(R.id.ui_theme)
        hotwordsField = findViewById(R.id.hotwords)
        endpointSilenceSpinner = findViewById(R.id.endpoint_silence)
        modelResidencySpinner = findViewById(R.id.model_residency)
        imeStatus = findViewById(R.id.ime_status)
        permissionStatus = findViewById(R.id.permission_status)
        permissionAction = findViewById(R.id.grant_permission)
        imeStatusIcon = findViewById(R.id.ime_status_icon)
        permissionStatusIcon = findViewById(R.id.permission_status_icon)
    }

    private fun populateSpinners() {
        uiLanguageSpinner.setEntries(R.array.ui_language_labels)
        uiThemeSpinner.setEntries(R.array.ui_theme_labels)
        endpointSilenceSpinner.setEntries(R.array.endpoint_silence_labels)
        modelResidencySpinner.setEntries(R.array.model_residency_labels)
        uiLanguageSpinner.setSelection(UiLanguage.entries.indexOf(currentUiLanguage(this)))
        uiThemeSpinner.setSelection(UiTheme.entries.indexOf(settingsStore.loadUiTheme()))
        uiLanguageSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyUiPreferences(
                    language = UiLanguage.entries[position.coerceIn(UiLanguage.entries.indices)],
                    theme = settingsStore.loadUiTheme(),
                )
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        uiThemeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyUiPreferences(
                    language = currentUiLanguage(this@SettingsActivity),
                    theme = UiTheme.entries[position.coerceIn(UiTheme.entries.indices)],
                )
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        modelResidencySpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyModelResidency(ModelResidency.entries.getOrElse(position) { ModelResidency.DEFAULT })
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun Spinner.setEntries(arrayResource: Int) {
        adapter = ArrayAdapter.createFromResource(
            this@SettingsActivity,
            arrayResource,
            android.R.layout.simple_spinner_item,
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun showSettings(settings: StreamingAsrSettings) {
        hotwordsField.setText(settings.hotwords.joinToString("\n"))
        endpointSilenceSpinner.setSelection(StreamingAsrSettings.SILENCE_CHOICES.indexOf(settings.silenceSeconds))
    }

    private fun showModelResidency(residency: ModelResidency) {
        modelResidencySpinner.setSelection(ModelResidency.entries.indexOf(residency))
    }

    private fun readSettings(): StreamingAsrSettings = StreamingAsrSettings.fromStored(
        hotwordsField.text.toString(),
        StreamingAsrSettings.SILENCE_CHOICES.getOrNull(endpointSilenceSpinner.selectedItemPosition)
            ?: StreamingAsrSettings.DEFAULT_SILENCE_SECONDS,
    )

    // Residency is a lifecycle switch, so it is persisted and applied the moment it is chosen.
    private fun applyModelResidency(residency: ModelResidency) {
        settingsStore.saveModelResidency(residency)
        ProcessAsr.configure(residency)
    }

    // AppCompat recreates the activity itself when either the locales or the night mode change.
    private fun applyUiPreferences(language: UiLanguage, theme: UiTheme) {
        if (language != currentUiLanguage(this)) AppCompatDelegate.setApplicationLocales(language.toLocaleList())
        if (theme != settingsStore.loadUiTheme()) {
            settingsStore.saveUiTheme(theme)
            AppCompatDelegate.setDefaultNightMode(theme.appCompatMode)
        }
    }

    private fun renderImeState() {
        val enabled = isImeEnabled()
        renderStatus(imeStatusIcon, imeStatus, enabled, if (enabled) R.string.ime_enabled else R.string.ime_disabled)
    }

    // Icon and text carry the state; colour only reinforces it for colour-blind users.
    private fun renderStatus(icon: ImageView, label: TextView, ok: Boolean, textRes: Int) {
        val color = getColor(if (ok) R.color.settings_status_ok else R.color.settings_status_warn)
        label.setText(textRes)
        label.setTextColor(color)
        icon.setImageResource(if (ok) R.drawable.ic_check_circle else R.drawable.ic_warning_circle)
        icon.imageTintList = ColorStateList.valueOf(color)
    }

    private fun isImeEnabled(): Boolean {
        val manager = getSystemService(InputMethodManager::class.java)
        return manager.enabledInputMethodList.any { method -> method.packageName == packageName }
    }

    private fun openInputMethodSettings() {
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }

    private fun renderPermissionState() {
        val granted = hasPermission()
        renderStatus(
            permissionStatusIcon,
            permissionStatus,
            granted,
            if (granted) R.string.permission_granted else R.string.permission_explanation,
        )
        permissionAction.visibility = if (granted) View.GONE else View.VISIBLE
    }

    private fun requestMicrophonePermission() {
        microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun hasPermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun bindAboutAndLegal() {
        val packageInfo = packageManager.getPackageInfo(packageName, 0)
        findViewById<TextView>(R.id.about_version).text = getString(
            R.string.about_version,
            packageInfo.versionName,
            packageInfo.longVersionCode,
        )
        findViewById<Button>(R.id.open_github_repository).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_REPOSITORY_URL)))
        }
        findViewById<TextView>(R.id.open_privacy_policy).setOnClickListener {
            openLegalDocument(LegalDocumentActivity.DOCUMENT_PRIVACY)
        }
        findViewById<TextView>(R.id.open_third_party_notices).setOnClickListener {
            openLegalDocument(LegalDocumentActivity.DOCUMENT_THIRD_PARTY)
        }
        findViewById<TextView>(R.id.open_model_attribution).setOnClickListener {
            openLegalDocument(LegalDocumentActivity.DOCUMENT_MODEL)
        }
        findViewById<TextView>(R.id.open_onnx_notices).setOnClickListener {
            openLegalDocument(LegalDocumentActivity.DOCUMENT_ONNX_NOTICES)
        }
    }

    private fun openLegalDocument(document: String) {
        startActivity(
            Intent(this, LegalDocumentActivity::class.java).putExtra(
                LegalDocumentActivity.EXTRA_DOCUMENT,
                document,
            ),
        )
    }

    companion object {
        const val EXTRA_REQUEST_MICROPHONE_PERMISSION = "request_microphone_permission"
        private const val GITHUB_REPOSITORY_URL = "https://github.com/kamjin3086/andriod-voice-ime"
    }
}
