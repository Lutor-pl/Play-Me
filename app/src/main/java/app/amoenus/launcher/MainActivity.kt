// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.core.content.ContextCompat
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

class MainActivity : ComponentActivity() {

    private lateinit var repo: AppRepository
    private lateinit var cache: ArtworkCache
    private lateinit var state: LauncherState
    private lateinit var plex: PlexEngine
    private lateinit var weather: WeatherController
    private lateinit var wallpapers: Wallpapers
    private var afterStoragePermission: (() -> Unit)? = null

    private val artworkEnabled = mutableStateOf(true)
    private val handler = Handler(Looper.getMainLooper())

    /** Bilder erst nach einer Weile im Hintergrund freigeben, damit kurze App-Wechsel flüssig bleiben. */
    private val releaseArtwork = Runnable { freeArtwork() }
    private var showUi: () -> Unit = {}
    private var uiDetached = false

    /** Anmeldeseite „Wer schaut gerade?“ anzeigen (Abmelden, Einschalten mit „Auswahl beim Einschalten“). */
    private val pickerVisible = mutableStateOf(false)

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (Profiles.enabled && Profiles.pickOnStart) pickerVisible.value = true
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            intent.data?.schemeSpecificPart?.let { cache.clear() }
            state.requestRefresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Profiles.init(this)
        repo = AppRepository(this)
        state = LauncherState(LauncherPrefs(this))
        I18n.init(this)
        // Play Me (eigene App) bekommt die Sprache des Launchers – jetzt und bei jeder Änderung
        val tellPlayMe: (String) -> Unit = { code ->
            runCatching { sendBroadcast(Intent("app.amoenus.playme.SET_LANGUAGE").setPackage(PLAY_ME_PACKAGE).putExtra("amoenus.lang", code)) }
        }
        I18n.onChosen = tellPlayMe; tellPlayMe(I18n.lang)
        plex = PlexEngine(this)
        weather = WeatherController(this)
        wallpapers = Wallpapers(this)
        if (intent?.getBooleanExtra(HomeIntegration.EXTRA_OPEN_ALL_APPS, false) == true) state.requestAllApps()
        // Anmeldeseite: nach „Abmelden“ (bleibt auch beim Neuaufbau) oder beim Kaltstart mit „Auswahl beim Einschalten“
        pickerVisible.value = Profiles.enabled && (Profiles.loggedOut ||
            (savedInstanceState == null && Profiles.pickOnStart && !Profiles.justPicked))
        Profiles.justPicked = false
        ContextCompat.registerReceiver(this, screenOnReceiver, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)

        val memoryClassMb = (getSystemService(ACTIVITY_SERVICE) as ActivityManager).memoryClass
        cache = ArtworkCache(minOf(memoryClassMb * 1024 * 1024 / 8, 16 * 1024 * 1024))
        val disk = DiskArtwork(this)
        val source = ArtworkSource(repo, cache, disk)
        // Kaltstart (z. B. nachdem das System den Launcher im Hintergrund beendet hat): Bilder der Leiste sofort aus den Dateien
        runCatching {
            val prefix = if (state.look().monochrome) "mono:" else ""
            state.favoriteApps().forEach { a -> disk.load(prefix + a.packageName, a.packageName)?.let { cache.put(prefix + a.packageName, it) } }
        }

        ContextCompat.registerReceiver(
            this,
            packageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_EXPORTED,
        )

        val versionName = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

        // Oberfläche als Funktion: im Hintergrund wird sie ganz abgebaut (gibt Grafikspeicher frei) und bei der Rückkehr neu aufgebaut
        showUi = { setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { FigtreeText {
                CompositionLocalProvider(
                    LocalArtworkEnabled provides artworkEnabled.value,
                    LocalArtworkSource provides source,
                ) {
                    // Plex verbunden? Erst dann gibt es den Plex Player als Kachel
                    LaunchedEffect(plex.configured) { state.plexConfigured = plex.configured }
                    LaunchedEffect(state.refreshTick) {
                        state.plexConfigured = plex.configured
                        state.onAppsLoaded(withContext(Dispatchers.IO) { repo.loadApps() })
                    }

                    var panel by remember { mutableStateOf(Panel.None) }
                    var appsTab by remember { mutableStateOf(AppsTab.All) }
                    // Nach dem Schließen eines Fensters den Fokus zurück in die Leiste holen
                    var dockFocusTick by remember { mutableIntStateOf(0) }
                    val scope = rememberCoroutineScope()
                    // Bei jeder Rückkehr neu prüfen (z. B. nach dem Einschalten der Bedienungshilfe)
                    val isDefault = remember(state.refreshTick) { HomeIntegration.isDefaultLauncher(this) }
                    val serviceOn = remember(state.refreshTick) { HomeIntegration.ensureServiceEnabled(this) }
                    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
                    var menuFromSettings by remember { mutableStateOf(false) }
                    var reorderPkg by remember { mutableStateOf<String?>(null) }
                    // Benutzer: welcher bearbeitet wird, ob gerade der erste angelegt wird, PIN-Abfrage beim Wechseln
                    var editProfile by remember { mutableStateOf<Profile?>(null) }
                    var editDetails by remember { mutableStateOf(false) }
                    var pinSetFor by remember { mutableStateOf<Profile?>(null) }
                    var creatingFirst by remember { mutableStateOf(false) }
                    var createFromPicker by remember { mutableStateOf(false) }
                    var pinCheckFor by remember { mutableStateOf<Profile?>(null) }
                    fun switchTo(p: Profile) {
                        if (p.id == Profiles.activeId) { Profiles.loggedOut = false; pickerVisible.value = false; panel = Panel.None; dockFocusTick++ }
                        else if (p.hasPin) pinCheckFor = p
                        else { Profiles.loggedOut = false; Profiles.justPicked = true; Profiles.setActive(p.id); recreate() }
                    }

                    fun closeAll() { panel = Panel.None; menuApp = null; reorderPkg = null; dockFocusTick++ }
                    LaunchedEffect(state.homePressed) { closeAll() }
                    LaunchedEffect(state.allAppsRequested) {
                        if (state.allAppsRequested > 0) { menuApp = null; reorderPkg = null; panel = Panel.AllApps }
                    }

                    // Plex: automatisch höchstens alle 6 Stunden abgleichen (Daten und Vorschaubilder).
                    // Dazwischen zeigt Amoenus den Zwischenspeicher; „Aktualisieren“ gleicht sofort ab.
                    val plexWanted = plex.configured && (state.showNewOnPlex.on || state.showContinueWatching.on)
                    LaunchedEffect(plexWanted) {
                        while (plexWanted) {
                            plex.autoRefresh()
                            kotlinx.coroutines.delay(15 * 60_000L)
                        }
                    }
                    LaunchedEffect(state.refreshTick) { if (plexWanted) plex.autoRefresh() }
                    // Welcher Schalter nach erfolgreicher Plex-Verbindung eingeschaltet wird
                    var plexToggle by remember { mutableStateOf<LauncherState.Toggle?>(null) }

                    // Zurück: jeweils eine Ebene höher, ganz oben zur Startseite. Auf der Startseite passiert nichts.
                    val goBack: () -> Unit = {
                        when (panel) {
                            Panel.None -> Unit
                            else -> if (panel.parent == Panel.None) closeAll() else panel = panel.parent
                        }
                    }
                    BackHandler(onBack = goBack)

                    Box(Modifier.fillMaxSize()) {
                      CompositionLocalProvider(LocalPanelBack provides goBack, LocalLook provides state.look()) {
                        // Solange ein Fenster offen ist, kann die Auswahl die Startseite nicht betreten
                        val windowOpen = panel != Panel.None || menuApp != null || !Profiles.welcomeDone ||
                            (pickerVisible.value && Profiles.enabled) || pinCheckFor != null || pinSetFor != null
                        // Hintergrund für „Alle Apps“ und „Bild auswählen“: Startseite alle 3 s klein abfotografieren, solange kein Fenster darüber liegt
                        val captureAllowed by rememberUpdatedState(panel == Panel.None && menuApp == null && pinCheckFor == null && pinSetFor == null && !createFromPicker)
                        LaunchedEffect(Unit) {
                            while (true) {
                                delay(3000)
                                if (captureAllowed && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) Backdrop.capture(this@MainActivity)
                            }
                        }
                        HomeScreen(
                            modifier = Modifier.blockEnter(windowOpen).focusGroup(),
                            // Alle Apps / Bild auswählen: Startseite darunter nicht zeichnen (Leistung, z. B. Mi Box) –
                            // diese Fenster zeigen stattdessen die weichgezeichnete Startseite als Hintergrund
                            covered = panel == Panel.AllApps || panel == Panel.Wallpaper,
                            state = state,
                            plex = plex,
                            weather = weather,
                            wallpapers = wallpapers,
                            homeButtonReady = isDefault || serviceOn,
                            focusTick = dockFocusTick,
                            onLaunch = ::launch,
                            onMenu = { menuFromSettings = false; menuApp = it },
                            onOpenAllApps = { panel = Panel.AllApps },
                            onOpenSettings = { panel = Panel.Settings },
                            onOpenPlexItem = ::playPlexItem,
                            onPlayPlexItem = ::resumePlexItem,
                            onPlayPlexKey = ::playPlexKey,
                            onOpenMedia = { safeStart(Intent(this@MainActivity, MediaActivity::class.java)) },
                            // Play Me bekommt Sprache und Hintergrund mit, damit sie aussieht wie der Launcher
                            onOpenPlayMe = {
                                safeStart(Intent().setClassName(PLAY_ME_PACKAGE, "app.amoenus.launcher.PlayMeActivity")
                                    .putExtra("amoenus.lang", I18n.lang)
                                    .putExtra("amoenus.background", Backgrounds.getOrNull(state.background)?.name))
                            },
                            onRefreshPlex = { scope.launch { plex.refresh() } },
                            onVoiceSearch = ::voiceSearch,
                            onOpenInputs = { panel = Panel.Inputs },
                            reorderPkg = reorderPkg,
                            onReorderMove = { d -> reorderPkg?.let { state.moveFavorite(it, d) } },
                            onReorderDone = { reorderPkg = null },
                            profile = Profiles.active,
                            onOpenUserMenu = { panel = Panel.UserMenu },
                        )
                        when (panel) {
                            Panel.None -> Unit
                            Panel.Settings -> SettingsPanel(
                                homeButtonReady = isDefault || serviceOn,
                                versionName = versionName,
                                onOpen = { if (it == Panel.Apps) appsTab = AppsTab.All; panel = it },
                                onSystemSettings = { openSettings(Settings.ACTION_SETTINGS) },
                            )
                            Panel.System -> SystemPanel(isDefault || serviceOn, onOpen = { panel = it }, onSystemSettings = { openSettings(Settings.ACTION_SETTINGS) })
                            Panel.Language -> LanguagePanel()
                            Panel.Interface -> InterfacePanel(state) { panel = it }
                            Panel.InterfaceApps -> InterfaceAppsPanel(state, plex, onConnectFor = { plexToggle = it; panel = Panel.PlexConnect }, onOpen = { panel = it })
                            Panel.PlexChannels -> PlexChannelsPanel(state, plex, onConnectFor = { plexToggle = it; panel = Panel.PlexConnect }, onOpen = { panel = it })
                            Panel.PlayerApps -> PlayerAppsPanel()
                            Panel.AppsDesign -> AppsDesignPanel(state)
                            // Plex verbinden: „Mit Plex anmelden“ (Code unter plex.tv/link)
                            Panel.PlexConnect -> PlexLinkDialog(
                                plex,
                                onConnected = { plexToggle?.set(true); plexToggle = null; panel = Panel.PlexChannels },
                                onCancel = { plexToggle = null; panel = Panel.PlexChannels },
                            )
                            Panel.Info -> InfoPanel(versionName)
                            Panel.Users -> UsersPanel(onOpen = { panel = it }, onEnableFirst = { creatingFirst = true; panel = Panel.UserCreate })
                            Panel.UserSwitch -> UserSwitchPanel(onPick = ::switchTo)
                            Panel.UserCreate -> UserCreatePanel(
                                editing = if (editDetails) editProfile else null,
                                wallpapers = wallpapers,
                                requestStorage = ::withStoragePermission,
                                onDone = { p ->
                                    if (creatingFirst && p != null) Profiles.switchEnabled(true)
                                    creatingFirst = false
                                    if (editDetails) { editDetails = false; editProfile = p ?: editProfile; panel = Panel.UserEdit }
                                    else panel = Panel.Users
                                },
                            )
                            Panel.UserManage -> UserManagePanel(onEdit = { editProfile = it; panel = Panel.UserEdit })
                            Panel.UserEdit -> editProfile?.let { ep ->
                                UserEditPanel(ep,
                                    onEditDetails = { editDetails = true; panel = Panel.UserCreate },
                                    onSetPin = { pinSetFor = ep },
                                    onDeleted = { editProfile = null; panel = Panel.UserManage })
                            }
                            Panel.UserMenu -> Profiles.active?.let { ap ->
                                UserMenuPanel(ap, onSwitch = { panel = Panel.UserSwitch },
                                    onLogout = { Profiles.loggedOut = true; panel = Panel.None; pickerVisible.value = true })
                            }
                            Panel.Weather -> WeatherPanel(state, weather) { panel = it }
                            Panel.WeatherLocation -> WeatherLocationPanel(weather) { panel = Panel.Weather }
                            Panel.DockCount -> DockCountPanel(state)
                            Panel.Wallpaper -> WallpaperPicker(state, wallpapers, onBack = goBack, requestStorage = ::withStoragePermission)
                            Panel.StatusBar -> StatusBarPanel(state)
                            Panel.HomeButton -> HomeButtonPanel(isDefault, serviceOn) {
                                openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            }
                            Panel.Apps -> AppsPanel(
                                state = state,
                                tab = appsTab,
                                onTab = { appsTab = it },
                                onMenu = { menuFromSettings = true; menuApp = it },
                                menuOpen = menuApp != null,
                            )
                            Panel.AllApps -> AllAppsScreen(state, onLaunch = ::launch, onMenu = { menuApp = it }, onBack = goBack, menuOpen = menuApp != null)
                            Panel.Inputs -> InputsPanel(::openInput)
                        }
                      }
                    }

                    // Erster Start nach der Installation: eigene Willkommensseite (nur Gletscher und Fenster)
                    var welcomeCreate by remember { mutableStateOf(false) }
                    if (!Profiles.welcomeDone) {
                        CompositionLocalProvider(LocalPanelBack provides { welcomeCreate = false }, LocalLook provides state.look()) {
                            Box(Modifier.blockEnter(welcomeCreate).focusGroup()) { WelcomeScreen(onCreateUser = { welcomeCreate = true }, onMainUser = { Profiles.finishWelcome(); dockFocusTick++ }, active = !welcomeCreate) }
                            if (welcomeCreate) UserCreatePanel(null, wallpapers, ::withStoragePermission) { p ->
                                welcomeCreate = false
                                if (p != null) { Profiles.switchEnabled(true); Profiles.finishWelcome(); dockFocusTick++ }
                            }
                        }
                    }
                    // Anmeldeseite über allem; „Hinzufügen“ öffnet „Benutzer anlegen“ darüber
                    if (pickerVisible.value && Profiles.enabled) {
                        CompositionLocalProvider(LocalPanelBack provides { if (createFromPicker) createFromPicker = false }, LocalLook provides state.look()) {
                            Box(Modifier.blockEnter(createFromPicker || pinCheckFor != null).focusGroup()) { ProfilePickerScreen(onPick = ::switchTo, onAdd = { createFromPicker = true }, active = !createFromPicker && pinCheckFor == null) }
                            if (createFromPicker) UserCreatePanel(null, wallpapers, ::withStoragePermission) { createFromPicker = false }
                        }
                    }
                    pinCheckFor?.let { p ->
                        CompositionLocalProvider(LocalLook provides state.look()) {
                            PinDialog(tr("PIN für %s").format(p.firstName), confirm = false, check = { Profiles.checkPin(p, it) },
                                onDone = { pinCheckFor = null; Profiles.loggedOut = false; Profiles.justPicked = true; Profiles.setActive(p.id); recreate() },
                                onCancel = { pinCheckFor = null })
                        }
                    }
                    pinSetFor?.let { p ->
                        CompositionLocalProvider(LocalLook provides state.look(), LocalPanelBack provides { pinSetFor = null }) {
                            PinDialog(tr("PIN festlegen"), confirm = true, onDone = { Profiles.setPin(p.id, it); editProfile = Profiles.list.firstOrNull { x -> x.id == p.id }; pinSetFor = null },
                                onCancel = { pinSetFor = null })
                        }
                    }

                    menuApp?.let { app ->
                        AppMenu(
                            app = app,
                            state = state,
                            onDismiss = {
                                // Menü aus der Favoritenleiste: Ist die App danach nicht mehr in der Leiste
                                // (abgeheftet oder ausgeblendet), die Auswahl zurück auf die Leiste setzen
                                val gone = state.favoriteApps().none { it.packageName == app.packageName }
                                menuApp = null
                                if (panel == Panel.None && gone) dockFocusTick++
                            },
                            onOpen = { launch(app) },
                            allowReorder = !menuFromSettings,
                            onReorder = { panel = Panel.None; reorderPkg = app.packageName },
                            onAppInfo = { openAppInfo(app.packageName) },
                            onUninstall = { uninstall(app.packageName) },
                        )
                    }
                }
            } }
        } }
        showUi()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(HomeIntegration.EXTRA_OPEN_ALL_APPS, false)) state.requestAllApps()
        else if (Intent.ACTION_MAIN == intent.action) state.onHomePressed()
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(releaseArtwork)
        artworkEnabled.value = true
        if (uiDetached) { uiDetached = false; showUi() }
        state.requestRefresh()
        // Zurück vom eigenen Player: Weiterschauen neu laden, sobald Plex den Fortschritt gespeichert hat
        val accountChanged = PlexEngine.takeAccountChanged(this)
        if (accountChanged) plex.reloadCredentials()
        if (PlayerSettings.takePlexDirty(this) || accountChanged) lifecycleScope.launch { kotlinx.coroutines.delay(1500); plex.refresh() }
    }

    override fun onStop() {
        super.onStop()
        handler.postDelayed(releaseArtwork, RELEASE_DELAY_MS)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Das System braucht Speicher: Bilder sofort freigeben, wenn wir nicht sichtbar sind.
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && !isVisibleToUser()) freeArtwork(keepIcons = level < ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    override fun onDestroy() {
        handler.removeCallbacks(releaseArtwork)
        unregisterReceiver(packageReceiver)
        runCatching { unregisterReceiver(screenOnReceiver) }
        super.onDestroy()
    }

    private fun isVisibleToUser() = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)

    private fun freeArtwork(keepIcons: Boolean = true) {
        artworkEnabled.value = false // Kacheln lassen ihre Bitmaps los
        // App-Bilder der Favoritenleiste (höchstens 16 MB) bleiben im Speicher, damit die Leiste beim Zurückkommen
        // sofort fertig dasteht und nicht sichtbar neu lädt; nur bei echter Speichernot auch sie freigeben
        if (!keepIcons) cache.clear()
        plex.clearMemory()           // Plex-Bilder ebenso (liegen weiter auf der Box)
        wallpapers.clearThumbs()     // Vorschaubilder eigener Hintergründe
        Profiles.clearAvatarCache()  // Profilbilder
        // Bildpunkte liegen außerhalb des Java-Speichers und werden erst nach dem Aufräumen frei – jetzt aufräumen,
        // damit der Speicher sofort anderen Apps (z. B. Plex) zur Verfügung steht.
        // Oberfläche ganz abbauen: Ohne Ansicht gibt das Fenster auch seinen Grafikspeicher (Ebenen, Texturen) frei.
        // Zustand (Seite, Favoriten, Plex) liegt außerhalb und bleibt erhalten; beim Zurückkommen wird neu aufgebaut.
        if (!isVisibleToUser() && !uiDetached) {
            uiDetached = true
            findViewById<android.view.ViewGroup>(android.R.id.content)?.removeAllViews()
        }
        handler.postDelayed({ Runtime.getRuntime().gc() }, 500)
    }

    private fun launch(app: AppEntry) {
        when (app.packageName) {
            // Plex Player ist keine eigene App: die Mediatheken öffnen
            PLEX_PLAYER_PKG -> safeStart(Intent(this, MediaActivity::class.java))
            // Play Me bekommt die Sprache des Launchers mit
            PLAY_ME_PACKAGE -> safeStart(Intent().setClassName(PLAY_ME_PACKAGE, "app.amoenus.launcher.PlayMeActivity")
                .putExtra("amoenus.lang", I18n.lang).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else -> safeStart(repo.launchIntent(app))
        }
    }

    /** Zum Durchsuchen von TV-Speicher und USB-Stick braucht es die Leseberechtigung. */
    private fun withStoragePermission(then: () -> Unit) {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES" else android.Manifest.permission.READ_EXTERNAL_STORAGE
        if (android.os.Build.VERSION.SDK_INT < 23 || checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) { then(); return }
        afterStoragePermission = then
        requestPermissions(arrayOf(perm), REQUEST_STORAGE)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_STORAGE) return
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) afterStoragePermission?.invoke()
        else Toast.makeText(this, tr("Zugriff auf Medien erforderlich"), Toast.LENGTH_SHORT).show()
        afterStoragePermission = null
    }

    /** Sprachsuche: Google Assistant bzw. Sprachsuche des Systems. */
    private fun voiceSearch() {
        if (safeStart(Intent(Intent.ACTION_ASSIST), toast = false)) return
        if (safeStart(Intent(Intent.ACTION_VOICE_COMMAND), toast = false)) return
        safeStart(Intent(android.speech.RecognizerIntent.ACTION_WEB_SEARCH))
    }

    /** TV-Eingang (HDMI, Antenne …) über das System öffnen. */
    private fun openInput(inputId: String) {
        safeStart(Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.buildChannelUriForPassthroughInput(inputId)))
    }

    /**
     * OK auf „Weiterschauen“ oder „Neu bei Plex“: Detailseite des Films bzw. der Serie in den Mediatheken
     * (mit Fortschritt und „Fortsetzen“) – nicht sofort abspielen. Ist „Plex-App“ eingestellt, öffnet die Plex-App.
     */
    private fun playPlexItem(item: PlexMediaItem) {
        if (PlayerSettings.externalApp(this) == PlayerSettings.PLEX_APP_PACKAGE) { openInPlex(item); return }
        val show = item.grandparentRatingKey
        when {
            item.isEpisode && show != null -> MediaActivity.openDetail(this, show, "show", item.ratingKey)
            item.isShow && item.ratingKey != null -> MediaActivity.openDetail(this, item.ratingKey!!, "show", item.openEpisodeRatingKey)
            item.ratingKey != null -> MediaActivity.openDetail(this, item.ratingKey!!, item.type ?: "movie", null)
            else -> openInPlex(item)
        }
    }

    /**
     * OK auf „Weiterschauen“ (Seite 2): sofort an der gemerkten Stelle weiterspielen. Nach Stopp oder Zurück geht
     * es zur Detailseite in den Mediatheken. Ist eine andere Player-App eingestellt, gilt deren Weg.
     */
    /** „Ansehen“ im Fenster nach langem OK auf „Weiterschauen“: wie OK auf die Kachel. */
    private fun playPlexKey(key: String) {
        val item = plex.continueWatching.firstOrNull { it.ratingKey == key }
        if (item != null) resumePlexItem(item) else PlayerActivity.start(this, key, -1, toDetail = true)
    }

    private fun resumePlexItem(item: PlexMediaItem) {
        val key = item.ratingKey
        when {
            PlayerSettings.externalApp(this) == PlayerSettings.PLEX_APP_PACKAGE -> openInPlex(item)
            PlayerSettings.externalApp(this) != null || key == null -> playPlexItem(item)
            else -> PlayerActivity.start(this, key, -1, toDetail = true)
        }
    }

    /**
     * Öffnet genau diesen Film bzw. diese Folge in der Plex-App – für „Neu bei Plex“ und „Weiterschauen“.
     * „Fortsetzen“/„Ansehen“ ist dort schon ausgewählt, ein OK startet die Wiedergabe.
     * (Der frühere Direkt-Abspiel-Link plex://server://… wird seit Plex 2026.23 nicht mehr unterstützt.)
     */
    private fun openInPlex(item: PlexMediaItem) {
        val link = plex.deepLink(item)
        if (link != null) {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse(link))
            if (link.startsWith("plex://")) view.setPackage(PLEX_PACKAGE)
            if (safeStart(view, toast = false)) return
        }
        val launch = packageManager.getLeanbackLaunchIntentForPackage(PLEX_PACKAGE)
            ?: packageManager.getLaunchIntentForPackage(PLEX_PACKAGE)
        if (launch != null) safeStart(launch)
        else Toast.makeText(this, tr("Plex-App ist nicht installiert"), Toast.LENGTH_SHORT).show()
    }

    private fun openAppInfo(pkg: String) = safeStart(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
    )

    @Suppress("DEPRECATION")
    private fun uninstall(pkg: String) = safeStart(
        Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.fromParts("package", pkg, null))
    )

    private fun openSettings(action: String) {
        // Manche Boxen (z. B. Mi Box) haben keine eigene Seite dafür: dann die Geräteeinstellungen öffnen
        // („frameworkpackagestubs“ ist nur ein Platzhalter, der „keine App“ meldet)
        val intent = Intent(action)
        val target = intent.resolveActivity(packageManager)?.packageName
        if (target == null || target.contains("frameworkpackagestubs") || !safeStart(intent, toast = false)) safeStart(Intent(Settings.ACTION_SETTINGS))
    }

    private fun safeStart(intent: Intent, toast: Boolean = true): Boolean = try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        if (toast) Toast.makeText(this, tr("Kann nicht geöffnet werden"), Toast.LENGTH_SHORT).show()
        false
    } catch (_: SecurityException) {
        if (toast) Toast.makeText(this, tr("Kann nicht geöffnet werden"), Toast.LENGTH_SHORT).show()
        false
    }

    private companion object {
        const val RELEASE_DELAY_MS = 30_000L
        const val REQUEST_STORAGE = 7
        const val PLEX_PACKAGE = "com.plexapp.android"
    }
}
