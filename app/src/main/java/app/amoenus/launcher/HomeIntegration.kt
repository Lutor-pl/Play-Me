// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

object HomeIntegration {

    /** Original-Launcher gängiger TV-Systeme (Android TV, Google TV, Xiaomi PatchWall). */
    val STOCK_LAUNCHERS = setOf(
        "com.google.android.tvlauncher",
        "com.google.android.apps.tv.launcherx",
        "com.google.android.leanbacklauncher",
        "com.mitv.tvhome",
    )

    fun homeIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    const val EXTRA_OPEN_ALL_APPS = "app.amoenus.launcher.OPEN_ALL_APPS"

    fun allAppsIntent(context: Context): Intent =
        homeIntent(context).putExtra(EXTRA_OPEN_ALL_APPS, true)

    /** Leitet das System die Home-Taste von sich aus zu uns? (z. B. nach dem ADB-Befehl) */
    fun isDefaultLauncher(context: Context): Boolean {
        val ri = context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )
        return ri?.activityInfo?.packageName == context.packageName
    }

    fun isServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val me = ComponentName(context, HomeButtonService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    /**
     * Schaltet die Bedienungshilfe „Amoenus Home-Taste“ selbst wieder ein, falls sie aus ist – z. B. nach einem
     * Update, bei dem das System sie abschaltet. Geht nur mit WRITE_SECURE_SETTINGS (einmalig per ADB:
     * `pm grant app.amoenus.launcher android.permission.WRITE_SECURE_SETTINGS`), sonst passiert nichts.
     * Andere eingeschaltete Bedienungshilfen bleiben erhalten.
     */
    fun ensureServiceEnabled(context: Context): Boolean {
        if (isServiceEnabled(context)) return true
        if (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return false
        return runCatching {
            val cr = context.contentResolver
            val me = ComponentName(context, HomeButtonService::class.java).flattenToString()
            val old = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val list = old.split(':').filter { it.isNotBlank() } + me
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            isServiceEnabled(context)
        }.getOrDefault(false)
    }

}
