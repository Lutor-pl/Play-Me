// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/** Eingebauter Plex Player als App-Eintrag (keine eigene App; öffnet die Mediatheken). */
const val PLEX_PLAYER_PKG = "app.amoenus.launcher.plexplayer"
val PLEX_PLAYER_ENTRY = AppEntry(PLEX_PLAYER_PKG, "app.amoenus.launcher.MediaActivity", "Amoenus Kino", true)
/** Plex Player und Play Me: eigene Glas-Kachel, zählen nicht zu den Plätzen der Leiste. */
fun isBuiltinPlayer(pkg: String) = pkg == PLEX_PLAYER_PKG || pkg == PLAY_ME_PACKAGE

class LauncherState(private val prefs: LauncherPrefs) {

    /** Eine Ein/Aus-Einstellung, die sich selbst speichert. */
    inner class Toggle(private val key: String, default: Boolean) {
        var on by mutableStateOf(prefs.bool(key, default)); private set
        fun toggle() { set(!on) }
        fun set(value: Boolean) { on = value; prefs.setBool(key, value) }
    }

    // Statusleiste
    val showVoiceSearch = Toggle("show_voice", true)
    val showInputs = Toggle("show_inputs", false)
    val showDate = Toggle("show_date", true)
    val showTime = Toggle("show_clock", true)
    val showNetwork = Toggle("show_network", true)


    /** Interface → Apps-Design (früher nur der Schalter „Monochrome Apps“). */
    var appsDesign by mutableStateOf(
        runCatching { AppsDesign.valueOf(prefs.string("apps_design") ?: "") }.getOrNull()
            ?: if (prefs.bool("monochrome", false)) AppsDesign.Monochrome else AppsDesign.Standard
    ); private set
    val waterdropApps = Toggle("waterdrop_apps", prefs.string("apps_design") == "Waterdrop")
    fun chooseAppsDesign(d: AppsDesign) { appsDesign = d; prefs.setString("apps_design", d.name) }

    // Apps auf der Startseite
    val showNewOnPlex = Toggle("plex_new", false)
    val showWeather = Toggle("show_weather", false)

    /** Eigenes Hintergrundbild (Pfad) oder null für einen eingebauten Verlauf. */
    var customWallpaper by mutableStateOf(prefs.string("custom_wallpaper")?.takeIf { java.io.File(it).exists() }); private set
    fun chooseCustomWallpaper(path: String) { customWallpaper = path; prefs.setString("custom_wallpaper", path) }
    val showContinueWatching = Toggle("plex_integration", false)

    /** Player: Plex Player (in den Launcher eingebaut) und Play Me (eigene App) – aus heißt ganz aus. */
    val plexPlayerOn = Toggle("player_plex", true)
    val playMeOn = Toggle("player_playme", true)
    /** Plex verbunden? (setzt die Startseite) – erst dann gibt es den Plex Player als Kachel. */
    var plexConfigured by mutableStateOf(false)

    /** Eingelesene Apps (ohne den eingebauten Plex Player). */
    private var loadedApps by mutableStateOf<List<AppEntry>>(emptyList())
    /** Apps der Leiste vom letzten Mal (Paket, Activity, Name, TV-App) – nur bis die echte Liste eingelesen ist. */
    private val dockSnapshot: List<AppEntry> = prefs.string(KEY_DOCK_SNAPSHOT).orEmpty().split('\n').mapNotNull { l ->
        l.split('\t').takeIf { it.size == 4 }?.let { AppEntry(it[0], it[1], it[2], it[3] == "1") }
    }
    /** Alle Apps für Leiste und „Alle Apps“: eingelesene Apps plus Plex Player, je nach den Schaltern unter „Player“. */
    val apps: List<AppEntry> get() {
        // Gleich nach einem Neustart, bevor die Apps eingelesen sind: die Leiste vom letzten Mal, damit sie sofort dasteht
        val list = loadedApps.ifEmpty { dockSnapshot }.filter { it.packageName != PLAY_ME_PACKAGE || playMeOn.on }
        return if (plexPlayerOn.on && plexConfigured) (list + PLEX_PLAYER_ENTRY).sortedBy { it.label.lowercase() } else list
    }
    /** Nur für Tests: Apps setzen, ohne die einmaligen Voreinstellungen. */
    internal fun setAppsForTest(list: List<AppEntry>) { loadedApps = list }
    val playMeInstalled: Boolean get() = loadedApps.any { it.packageName == PLAY_ME_PACKAGE }
    var favorites by mutableStateOf(prefs.favorites); private set
    var hidden by mutableStateOf(prefs.hidden); private set
    var background by mutableIntStateOf(prefs.background.coerceIn(0, Backgrounds.lastIndex)); private set

    /** Wie viele App-Plätze die Leiste hat (ohne die Kachel „Alle Apps“). */
    var dockSlots by mutableIntStateOf(prefs.dockSlots.coerceIn(MIN_SLOTS, MAX_SLOTS)); private set

    /** Wird erhöht, wenn Apps neu eingelesen werden sollen (Installation, Deinstallation, Rückkehr). */
    var refreshTick by mutableIntStateOf(0); private set

    /** Wird erhöht, wenn die Home-Taste gedrückt wird, während der Launcher schon vorne ist. */
    var homePressed by mutableIntStateOf(0); private set

    fun requestRefresh() { refreshTick++ }

    /** Neue App-Liste übernehmen. Beim allerersten Laden wird YouTube vorne in die Leiste gelegt. */
    fun onAppsLoaded(list: List<AppEntry>) {
        loadedApps = list
        saveDockSnapshot()
        // Einmalig: Plex Player und Play Me, die früher fest links in der Leiste standen, als Favoriten vorn einreihen
        if (!prefs.bool("players_in_favorites", false) && list.isNotEmpty()) {
            prefs.setBool("players_in_favorites", true)
            val add = listOfNotNull(PLEX_PLAYER_PKG.takeIf { plexConfigured }, PLAY_ME_PACKAGE.takeIf { p -> list.any { it.packageName == p } }).filter { it !in favorites }
            if (add.isNotEmpty()) { favorites = add + favorites; prefs.favorites = favorites }
        }
        if (prefs.defaultsApplied || list.isEmpty()) return
        prefs.defaultsApplied = true
        val youtube = DEFAULT_FAVORITES.firstOrNull { pkg -> list.any { it.packageName == pkg } } ?: return
        if (youtube !in favorites) {
            favorites = (listOf(youtube) + favorites).take(MAX_SLOTS)
            prefs.favorites = favorites; saveDockSnapshot()
        }
    }
    fun onHomePressed() { homePressed++ }

    private fun saveDockSnapshot() {
        if (loadedApps.isEmpty()) return
        val text = favoriteApps().filter { it.packageName != PLEX_PLAYER_PKG }
            .joinToString("\n") { listOf(it.packageName, it.activityName, it.label.replace('\t', ' ').replace('\n', ' '), if (it.isTvApp) "1" else "0").joinToString("\t") }
        if (text != prefs.string(KEY_DOCK_SNAPSHOT)) prefs.setString(KEY_DOCK_SNAPSHOT, text)
    }

    /** Wird erhöht, wenn „Alle Apps“ von außen geöffnet werden soll (mi-Taste). */
    var allAppsRequested by mutableIntStateOf(0); private set
    fun requestAllApps() { allAppsRequested++ }

    fun favoriteApps(): List<AppEntry> {
        val byPkg = apps.associateBy { it.packageName }
        // Plex Player und Play Me zählen nicht zu den eingestellten Plätzen
        var n = 0
        return favorites.mapNotNull { byPkg[it] }.filter { isBuiltinPlayer(it.packageName) || n++ < dockSlots }
    }

    /** Leiste voll? Nicht mehr installierte Favoriten sowie Plex Player und Play Me zählen nicht mit. */
    fun favoritesFull(): Boolean = favoriteApps().count { !isBuiltinPlayer(it.packageName) } >= dockSlots

    fun visibleApps(): List<AppEntry> = apps.filter { it.packageName !in hidden }
    fun hiddenApps(): List<AppEntry> = apps.filter { it.packageName in hidden }

    fun isFavorite(pkg: String) = pkg in favorites

    /** Gibt false zurück, wenn die Leiste schon voll ist. */
    fun toggleFavorite(pkg: String): Boolean {
        if (pkg !in favorites && favoritesFull() && !isBuiltinPlayer(pkg)) return false
        // Einträge deinstallierter Apps dabei aufräumen
        val installed = apps.mapTo(HashSet()) { it.packageName }
        val current = if (installed.isEmpty()) favorites else favorites.filter { it in installed }
        favorites = if (pkg in current) current - pkg else current + pkg
        prefs.favorites = favorites; saveDockSnapshot()
        return true
    }

    fun moveFavorite(pkg: String, delta: Int) {
        val list = favoriteApps().map { it.packageName }.toMutableList()
        val from = list.indexOf(pkg)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, list.lastIndex)
        list.add(to, list.removeAt(from))
        favorites = list
        prefs.favorites = list; saveDockSnapshot()
    }

    fun setHidden(pkg: String, hide: Boolean) {
        hidden = if (hide) hidden + pkg else hidden - pkg
        prefs.hidden = hidden
    }


    fun chooseDockSlots(n: Int) {
        dockSlots = n.coerceIn(MIN_SLOTS, MAX_SLOTS)
        prefs.dockSlots = dockSlots
    }

    fun chooseBackground(i: Int) {
        background = i.coerceIn(0, Backgrounds.lastIndex)
        prefs.background = background
        customWallpaper = null
        prefs.setString("custom_wallpaper", null)
    }

    companion object {
        /** Einstellbare Zahl der App-Plätze in der Leiste; dazu kommt immer „Alle Apps“. */
        const val MIN_SLOTS = 3
        const val MAX_SLOTS = 8
        private const val KEY_DOCK_SNAPSHOT = "dock_snapshot"

        /** YouTube für Android TV, sonst die Handy-Version (z. B. auf manchen Sticks). */
        val DEFAULT_FAVORITES = listOf("com.google.android.youtube.tv", "com.google.android.youtube")
    }
}
