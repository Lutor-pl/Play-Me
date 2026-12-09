// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build

/** Eine startbare App. Pro Paket gibt es genau einen Eintrag (TV-Aktivität bevorzugt). */
data class AppEntry(
    val packageName: String,
    val activityName: String,
    val label: String,
    val isTvApp: Boolean,
)

class AppRepository(private val context: Context) {
    private val pm: PackageManager = context.packageManager

    fun loadApps(): List<AppEntry> {
        val result = LinkedHashMap<String, AppEntry>()
        fun collect(category: String, tv: Boolean) {
            for (ri in query(Intent(Intent.ACTION_MAIN).addCategory(category))) {
                val ai = ri.activityInfo ?: continue
                if (ai.packageName == context.packageName || result.containsKey(ai.packageName)) continue
                result[ai.packageName] = AppEntry(ai.packageName, ai.name, ri.loadLabel(pm).toString(), tv)
            }
        }
        collect(Intent.CATEGORY_LEANBACK_LAUNCHER, tv = true)
        collect(Intent.CATEGORY_LAUNCHER, tv = false)
        return result.values.sortedBy { it.label.lowercase() }
    }

    private fun query(intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

    fun launchIntent(app: AppEntry): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(if (app.isTvApp) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER)
            .setClassName(app.packageName, app.activityName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    /**
     * Lädt Banner (bevorzugt) oder Icon und rendert es sofort in eine kleine Bitmap.
     * Das Original-Drawable wird danach verworfen. So bleibt nur die kleine Bitmap im Speicher.
     */
    fun loadArtwork(app: AppEntry): Artwork? = try {
        val cn = ComponentName(app.packageName, app.activityName)
        val banner = pm.getActivityBanner(cn) ?: pm.getApplicationBanner(app.packageName)
        if (banner != null) {
            Artwork(banner.render(BANNER_W, BANNER_H), isBanner = true)
        } else {
            Artwork(pm.getActivityIcon(cn).render(ICON_SIZE, ICON_SIZE), isBanner = false)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    fun loadIcon(app: AppEntry): Artwork? = try {
        Artwork(pm.getActivityIcon(ComponentName(app.packageName, app.activityName)).render(ICON_SIZE, ICON_SIZE), isBanner = false)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun Drawable.render(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, w, h)
        draw(Canvas(bmp))
        return bmp
    }

    companion object {
        // Passt zu einer Kachel von ca. 160 dp Breite auf einem 1080p-Fernseher.
        const val BANNER_W = 320
        const val BANNER_H = 180
        const val ICON_SIZE = 96
    }
}
