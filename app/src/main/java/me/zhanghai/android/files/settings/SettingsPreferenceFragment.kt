/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import me.zhanghai.android.files.R
import me.zhanghai.android.files.terminal.Termux
import me.zhanghai.android.files.util.createAppNotificationSettings
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.ui.theme.night.NightMode
import me.zhanghai.android.files.ui.theme.night.NightModeHelper
import me.zhanghai.android.files.ui.view.PreferenceFragmentCompat

class SettingsPreferenceFragment : PreferenceFragmentCompat() {
    private lateinit var localePreference: LocalePreference

    // Раздел «Рекомендации»: что стоит настроить
    private lateinit var recommendationsCategory: PreferenceCategory
    private lateinit var notificationPermissionPreference: Preference
    private lateinit var termuxInstallPreference: Preference
    private lateinit var termuxPermissionPreference: Preference
    private lateinit var termuxStoragePreference: Preference
    private lateinit var termuxExternalAppsPreference: Preference

    private val requestTermuxPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(), ::onRequestTermuxPermissionResult
    )

    override fun onCreatePreferencesFix(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.settings)

        recommendationsCategory = requirePreference(R.string.pref_key_recommendations)
        // «Уведомления выключены»: mftlrs сам спрашивает о них только два раза (FileListPermissions)
        notificationPermissionPreference = requirePreference(R.string.pref_key_notification_permission)
        // Зачем они — тот же текст, что в окне объяснения; ниже — что сделать
        notificationPermissionPreference.summary = getString(R.string.permission_notification_message) + "\n\n" +
            getString(R.string.settings_notification_permission_summary)
        notificationPermissionPreference.setOnPreferenceClickListener {
            requireContext().startActivitySafe(Intent::class.createAppNotificationSettings())
            true
        }
        termuxInstallPreference = requirePreference(R.string.pref_key_termux_install)
        termuxInstallPreference.setOnPreferenceClickListener {
            requireContext().startActivitySafe(Termux.createInstallIntent())
            true
        }
        termuxPermissionPreference = requirePreference(R.string.pref_key_termux_permission)
        termuxPermissionPreference.setOnPreferenceClickListener {
            requestTermuxPermissionLauncher.launch(Termux.PERMISSION_RUN_COMMAND)
            true
        }
        termuxStoragePreference = requirePreference(R.string.pref_key_termux_storage)
        termuxStoragePreference.setOnPreferenceClickListener {
            Termux.openWithCommand(
                Termux.SETUP_STORAGE_COMMAND, R.string.termux_command_copied, requireContext()
            )
            true
        }
        termuxExternalAppsPreference = requirePreference(R.string.pref_key_termux_external_apps)
        termuxExternalAppsPreference.setOnPreferenceClickListener {
            Termux.openWithCommand(
                Termux.ALLOW_EXTERNAL_APPS_COMMAND, R.string.termux_command_copied, requireContext()
            )
            true
        }

        localePreference = requirePreference(R.string.pref_key_locale)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            localePreference.setApplicationLocalesPre33 = { locales ->
                val activity = requireActivity() as SettingsActivity
                activity.setApplicationLocalesPre33(locales)
            }
        }
    }

    private fun <T : Preference> requirePreference(keyRes: Int): T =
        preferenceScreen.findPreference(getString(keyRes))!!

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        val viewLifecycleOwner = viewLifecycleOwner
        // The following may end up passing the same lambda instance to the observer because it has
        // no capture, and result in an IllegalArgumentException "Cannot add the same observer with
        // different lifecycles" if activity is finished and instantly started again. To work around
        // this, always use an instance method reference.
        // https://stackoverflow.com/a/27524543
        //Settings.NIGHT_MODE.observe(viewLifecycleOwner) { NightModeHelper.sync() }
        Settings.NIGHT_MODE.observe(viewLifecycleOwner, this::onNightModeChanged)
    }

    private fun onNightModeChanged(nightMode: NightMode) {
        NightModeHelper.sync()
    }

    override fun onResume() {
        super.onResume()

        // Разрешения могли выдать, Termux — поставить или удалить в другом приложении: пункты обновляются при
        // возврате
        updateRecommendations()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Refresh locale preference summary because we aren't notified for an external change
            // between system default and the locale that's the current system default.
            localePreference.notifyChanged()
        }
    }

    // Пункты Termux — для своего случая: не установлен — «Установить», установлен — шаги настройки, что не сделаны
    private fun updateRecommendations() {
        val context = requireContext()
        notificationPermissionPreference.isVisible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        val isTermuxInstalled = Termux.isInstalled
        termuxInstallPreference.isVisible = !isTermuxInstalled
        termuxPermissionPreference.isVisible = isTermuxInstalled && !Termux.hasRunCommandPermission(context)
        termuxStoragePreference.isVisible = isTermuxInstalled && !Termux.hasStorageAccess
        termuxExternalAppsPreference.isVisible = isTermuxInstalled && !Termux.isExternalAppsAccepted
        recommendationsCategory.isVisible = (0 until recommendationsCategory.preferenceCount)
            .any { recommendationsCategory.getPreference(it).isVisible }
    }

    // Android больше не показывает окно (два отказа) — разрешение mftlrs в «О приложении»
    private fun onRequestTermuxPermissionResult(isGranted: Boolean) {
        if (!isGranted && !shouldShowRequestPermissionRationale(Termux.PERMISSION_RUN_COMMAND)) {
            requireContext().startActivitySafe(
                Intent(
                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", requireContext().packageName, null)
                )
            )
        }
        updateRecommendations()
    }
}
