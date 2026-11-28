/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.preference.Preference
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.createAppNotificationSettings
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.ui.theme.night.NightMode
import me.zhanghai.android.files.ui.theme.night.NightModeHelper
import me.zhanghai.android.files.ui.view.PreferenceFragmentCompat

class SettingsPreferenceFragment : PreferenceFragmentCompat() {
    private lateinit var localePreference: LocalePreference
    private lateinit var notificationPermissionPreference: Preference

    override fun onCreatePreferencesFix(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.settings)

        // «Уведомления выключены»: mftlrs сам спрашивает о них только два раза (FileListPermissions)
        notificationPermissionPreference =
            preferenceScreen.findPreference(getString(R.string.pref_key_notification_permission))!!
        // Зачем они — тот же текст, что в окне объяснения; ниже — что сделать
        notificationPermissionPreference.summary = getString(R.string.permission_notification_message) + "\n\n" +
            getString(R.string.settings_notification_permission_summary)
        notificationPermissionPreference.setOnPreferenceClickListener {
            requireContext().startActivitySafe(Intent::class.createAppNotificationSettings())
            true
        }

        localePreference = preferenceScreen.findPreference(getString(R.string.pref_key_locale))!!
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            localePreference.setApplicationLocalesPre33 = { locales ->
                val activity = requireActivity() as SettingsActivity
                activity.setApplicationLocalesPre33(locales)
            }
        }
    }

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

        // Разрешение могли выдать в настройках системы — пункт пропадает при возврате
        notificationPermissionPreference.isVisible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            requireContext().checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Refresh locale preference summary because we aren't notified for an external change
            // between system default and the locale that's the current system default.
            localePreference.notifyChanged()
        }
    }
}
