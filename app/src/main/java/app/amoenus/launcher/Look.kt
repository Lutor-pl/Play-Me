// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.runtime.compositionLocalOf

/** Wie die App-Kacheln aussehen (Interface → Apps-Design). */
enum class AppsDesign(val title: String, val subtitle: String) {
    Standard("Standard", "Originale App-Farben"),
    Monochrome("Monochrome Apps", "Weiße Kacheln, dunkles Logo · 80 % Deckkraft"),
}

/**
 * Aussehen der App-Kacheln an einem Ort (Interface → Apps-Design). Die Fenster sind immer Mattglas.
 */
data class Look(
    val appsDesign: AppsDesign = AppsDesign.Standard,
    val waterdropApps: Boolean = false,  // Apps-Design → Lupe (auf Standard oder Monochrom)
) {
    val monochrome get() = appsDesign == AppsDesign.Monochrome
}

val LocalLook = compositionLocalOf { Look() }

fun LauncherState.look() = Look(
    appsDesign = appsDesign,
    waterdropApps = waterdropApps.on,
)
