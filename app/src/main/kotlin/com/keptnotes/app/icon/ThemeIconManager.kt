package com.keptnotes.app.icon

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import com.keptnotes.app.data.local.ThemeMode

/**
 * Dynamically switches Keepnotes' home-screen launcher icon between Light and Dark
 * using Android <activity-alias> components, so the icon reliably updates across
 * all Android launchers when the system or in-app theme changes.
 */
object ThemeIconManager {
    private const val ALIAS_LIGHT = "com.keptnotes.app.LauncherLight"
    private const val ALIAS_DARK = "com.keptnotes.app.LauncherDark"

    fun isSystemDarkMode(context: Context, configuration: Configuration = context.resources.configuration): Boolean {
        return (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun syncIcon(
        context: Context,
        themeMode: ThemeMode,
        configuration: Configuration = context.resources.configuration,
    ) {
        val useDark = when (themeMode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> isSystemDarkMode(context, configuration)
        }
        setDarkIconEnabled(context, useDark)
    }

    fun setDarkIconEnabled(context: Context, useDark: Boolean) {
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val pkg = appContext.packageName

        val enableComp = ComponentName(pkg, if (useDark) ALIAS_DARK else ALIAS_LIGHT)
        val disableComp = ComponentName(pkg, if (useDark) ALIAS_LIGHT else ALIAS_DARK)

        val enableState = runCatching { pm.getComponentEnabledSetting(enableComp) }
            .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        val disableState = runCatching { pm.getComponentEnabledSetting(disableComp) }
            .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

        val alreadyEnabled = enableState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (!useDark && enableState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        val alreadyDisabled = disableState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
            (!useDark && disableState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

        if (alreadyEnabled && alreadyDisabled) return

        // Always enable target alias BEFORE disabling the old one so the launcher never sees zero icons
        runCatching {
            pm.setComponentEnabledSetting(
                enableComp,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        runCatching {
            pm.setComponentEnabledSetting(
                disableComp,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
