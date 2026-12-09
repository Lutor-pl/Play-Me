// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val AUDIO_EXT = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma", "alac", "aiff", "aif", "ape", "mka")

/**
 * Musik-Wiedergabe in Play Me: ein Ordner als Wiedergabeliste. Läuft nur, solange Play Me offen ist –
 * beim Verlassen, beim Wechsel der Kategorie (Häuschen-Menü) und beim Start eines Films hört sie auf.
 */
object PmMusic {
    data class Track(val source: PmSource, val entry: PmEntry)

    var queue by mutableStateOf<List<Track>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableStateOf(false); private set
    /** Angaben aus der Datei (Titel, Interpret, Album) und Cover. */
    var title by mutableStateOf(""); private set
    var artist by mutableStateOf(""); private set
    var album by mutableStateOf(""); private set
    var cover by mutableStateOf<Bitmap?>(null); private set

    private var player: MediaPlayer? = null
    private var order: List<Int> = emptyList()
    private var app: Context? = null
    private var browserOf: ((PmSource) -> PmBrowser)? = null
    private var generation = 0

    val active get() = queue.isNotEmpty()
    val current get() = queue.getOrNull(index)
    val next get() = order.indexOf(index).let { i -> order.getOrNull(i + 1)?.let { queue.getOrNull(it) } ?: if (repeat) queue.getOrNull(order.firstOrNull() ?: -1) else null }

    fun start(c: Context, browser: (PmSource) -> PmBrowser, tracks: List<Track>, startAt: Int, shuffled: Boolean) {
        if (tracks.isEmpty()) return
        app = c.applicationContext; browserOf = browser
        queue = tracks; shuffle = shuffled
        order = if (shuffled) (tracks.indices - startAt).shuffled().let { listOf(startAt) + it } else tracks.indices.toList()
        if (shuffled && startAt == 0) order = tracks.indices.shuffled()
        playIndex(order.first())
    }

    fun toggle() { val p = player ?: return; if (p.isPlaying) { p.pause(); playing = false } else { p.start(); playing = true } }
    fun nextTrack() { val i = order.indexOf(index); val n = order.getOrNull(i + 1) ?: if (repeat) order.first() else null; if (n != null) playIndex(n) else stop() }
    fun prevTrack() {
        if (position > 4000) { seekTo(0); return }
        val i = order.indexOf(index); order.getOrNull(i - 1)?.let { playIndex(it) } ?: seekTo(0)
    }
    fun seekBy(ms: Long) = seekTo((position + ms).coerceIn(0, maxOf(duration - 1000, 0)))
    fun seekTo(ms: Long) { runCatching { player?.seekTo(ms.toInt()) }; position = ms }
    fun toggleShuffle() {
        shuffle = !shuffle
        order = if (shuffle) listOf(index) + (queue.indices - index).shuffled() else queue.indices.toList()
    }
    fun toggleRepeat() { repeat = !repeat }

    fun stop() {
        generation++
        runCatching { player?.release() }; player = null
        queue = emptyList(); playing = false; position = 0; duration = 0; cover = null
    }

    /** Für die Fortschrittsanzeige regelmäßig aufrufen. */
    fun poll() { val p = player ?: return; runCatching { if (p.isPlaying || !playing) position = p.currentPosition.toLong() } }

    private fun playIndex(i: Int) {
        val t = queue.getOrNull(i) ?: return
        val gen = ++generation
        index = i; position = 0; duration = 0; playing = false
        title = t.entry.base; artist = ""; album = ""; cover = null
        runCatching { player?.release() }; player = null
        Thread({
            val url = runCatching { browserOf!!(t.source).url(t.entry.path) }.getOrNull() ?: return@Thread
            if (gen != generation) return@Thread
            val mp = MediaPlayer()
            runCatching {
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                mp.setDataSource(url)
                mp.setOnCompletionListener { if (gen == generation) android.os.Handler(android.os.Looper.getMainLooper()).post { nextTrack() } }
                mp.setOnErrorListener { _, _, _ -> if (gen == generation) android.os.Handler(android.os.Looper.getMainLooper()).post { nextTrack() }; true }
                mp.prepare()
            }.onFailure {
                android.util.Log.w("PlayMeMusic", "kann ${t.entry.name} nicht abspielen: $it")
                mp.release()
                if (gen == generation) android.os.Handler(android.os.Looper.getMainLooper()).post { nextTrack() }
                return@Thread
            }
            if (gen != generation) { mp.release(); return@Thread }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (gen != generation) { mp.release(); return@post }
                player = mp; duration = mp.duration.toLong().coerceAtLeast(0); mp.start(); playing = true
            }
            // Angaben und Cover aus der Datei; sonst ein Bild im Ordner (cover.jpg, folder.jpg …)
            runCatching {
                val r = MediaMetadataRetriever()
                try {
                    if (url.startsWith("http")) r.setDataSource(HttpRangeSource(url)) else r.setDataSource(url)
                    val ti = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    val ar = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    val al = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    val pic = r.embeddedPicture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (gen != generation) return@post
                        ti?.takeIf { it.isNotBlank() }?.let { title = it }; artist = ar.orEmpty(); album = al.orEmpty(); if (pic != null) cover = pic
                    }
                } finally { r.release() }
            }
            if (cover == null) {
                val dir = t.entry.path.substringBeforeLast('/', "")
                val b = browserOf!!(t.source)
                val img = runCatching {
                    kotlinx.coroutines.runBlocking {
                        val names = b.list(dir).filter { it.isImage }
                        val pick = names.firstOrNull { it.base.lowercase() in setOf("cover", "folder", "front", "album") } ?: names.firstOrNull()
                        pick?.let { b.image(it.path, 600) }
                    }
                }.getOrNull()
                if (img != null) android.os.Handler(android.os.Looper.getMainLooper()).post { if (gen == generation && cover == null) cover = img }
            }
        }, "playme-music").apply { isDaemon = true }.start()
    }
}

private fun mmss(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

/** Große Wiedergabe-Ansicht: Cover, Titel, wählbarer Fortschrittsbalken, Knöpfe – Bedienung wie im Film-Player. Zurück schließt (Musik läuft weiter). */
@Composable
fun MusicView(onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    LaunchedEffect(PmMusic.index, PmMusic.playing) { while (true) { PmMusic.poll(); delay(500) } }
    LaunchedEffect(PmMusic.active) { if (!PmMusic.active) onClose() }
    // Wie im Film-Player: ▲ ▼ zwischen Fortschrittsbalken und Knöpfen, auf dem Balken ◀ ▶ je 10 s; Stopp beendet
    // Nach 20 Sekunden ohne Taste: Aurora über allem (schont OLED – nichts steht still); jede Taste weckt nur auf
    var lastKey by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var dream by remember { mutableStateOf(false) }
    LaunchedEffect(lastKey) { delay(20_000); dream = true }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown) lastKey = System.currentTimeMillis()
        if (dream) { if (e.type == KeyEventType.KeyUp) dream = false; return@onPreviewKeyEvent true }
        false
    }) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).onPreviewKeyEvent { e ->
        val keys = setOf(Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaNext, Key.MediaPrevious,
            Key.MediaStop, Key.MediaFastForward, Key.MediaRewind)
        if (e.key !in keys) return@onPreviewKeyEvent false
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
        when (e.key) {
            Key.MediaPrevious -> PmMusic.prevTrack()
            Key.MediaNext -> PmMusic.nextTrack()
            Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> PmMusic.toggle()
            Key.MediaStop -> { PmMusic.stop(); onClose() }
            Key.MediaFastForward -> PmMusic.seekBy(10_000)
            Key.MediaRewind -> PmMusic.seekBy(-10_000)
        }
        true
    }, contentAlignment = Alignment.Center) {
        Column(Modifier.width(480.dp).background(Color(0xFF0E171E).copy(alpha = 0.9f), RoundedCornerShape(28.dp)).frosted(RoundedCornerShape(28.dp))
            .padding(horizontal = 26.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(220.dp).clip(RoundedCornerShape(18.dp))
                .background(Brush.radialGradient(listOf(Color(0xFF3B4A58), Color(0xFF0F151C)))), contentAlignment = Alignment.Center) {
                val c = PmMusic.cover
                if (c != null) Image(c.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Outlined.MusicNote, null, tint = MediaUi.Orange, modifier = Modifier.size(90.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(PmMusic.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val cur = PmMusic.current
            Text(listOfNotNull(PmMusic.artist.ifBlank { null }, PmMusic.album.ifBlank { null }, cur?.entry?.ext?.uppercase()).joinToString(" · "),
                color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            val d = PmMusic.duration
            // Fortschrittsbalken wählbar wie im Film-Player: ◀ ▶ schieben die Zielstelle (gehalten immer schneller),
            // OK oder eine Sekunde Pause springt dorthin
            val barInteraction = remember { MutableInteractionSource() }
            val barFocused by barInteraction.collectIsFocusedAsState()
            var target by remember { mutableStateOf<Long?>(null) }
            LaunchedEffect(target) { val t = target ?: return@LaunchedEffect; delay(1000); PmMusic.seekTo(t); target = null }
            LaunchedEffect(barFocused) { if (!barFocused) target?.let { PmMusic.seekTo(it); target = null } }
            Box(Modifier.fillMaxWidth().height(18.dp).onPreviewKeyEvent { e ->
                    val dir = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                    if (dir != 0) {
                        if (e.type == KeyEventType.KeyDown) {
                            val step = 10_000L * (1 + e.nativeKeyEvent.repeatCount / 4).coerceAtMost(12)
                            target = ((target ?: PmMusic.position) + dir * step).coerceIn(0, maxOf(d - 1000, 0))
                        }
                        return@onPreviewKeyEvent true
                    }
                    if ((e.key == Key.DirectionCenter || e.key == Key.Enter) && target != null) {
                        if (e.type == KeyEventType.KeyUp) { PmMusic.seekTo(target!!); target = null }
                        return@onPreviewKeyEvent true
                    }
                    false
                }.focusable(interactionSource = barInteraction), contentAlignment = Alignment.CenterStart) {
                val h = if (barFocused) 8.dp else 4.dp
                val shownPos = target ?: PmMusic.position
                Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = if (barFocused) 0.35f else 0.2f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(if (d > 0) (shownPos.toFloat() / d).coerceIn(0f, 1f) else 0f).background(MediaUi.Orange))
                }
                // Zielpunkt, solange gewählt
                if (barFocused && d > 0) Box(Modifier.fillMaxWidth((shownPos.toFloat() / d).coerceIn(0.01f, 1f)), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color.White))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(mmss(target ?: PmMusic.position), color = if (target != null) Color.White else Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                Text(if (d > 0) mmss(d) else "–:––", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                MusicButton(Icons.Outlined.Shuffle, PmMusic.shuffle) { PmMusic.toggleShuffle() }
                MusicButton(Icons.Outlined.SkipPrevious, false) { PmMusic.prevTrack() }
                MusicButton(if (PmMusic.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, false, big = true, modifier = Modifier.focusRequester(first)) { PmMusic.toggle() }
                MusicButton(Icons.Outlined.SkipNext, false) { PmMusic.nextTrack() }
                MusicButton(Icons.Outlined.Repeat, PmMusic.repeat) { PmMusic.toggleRepeat() }
            }
            PmMusic.next?.let {
                Text(tr("Als Nächstes: %s").format(it.entry.base), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.dp))
            }
        }
    }
    androidx.compose.animation.AnimatedVisibility(dream, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(1500)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(400))) { Aurora() }
    }
}

/** Bildschirmschoner „Aurora“: weiche Farbwolken (aus dem Cover) ziehen langsam, Titel und Interpret wandern mit. */
@Composable
private fun Aurora() {
    val cols = remember(PmMusic.cover) { auroraColors(PmMusic.cover) }
    var sec by remember { mutableFloatStateOf(0f) }  // Sekunden seit Start
    LaunchedEffect(Unit) { var start = 0L; while (true) withFrameNanos { if (start == 0L) start = it; sec = ((it - start) / 1e9).toFloat() } }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            cols.forEachIndexed { i, c ->
                val x = w / 2 + w * 0.4f * kotlin.math.sin(sec * 0.13f + i * 1.7f)
                val y = h / 2 + h * 0.38f * kotlin.math.cos(sec * 0.11f + i * 2.3f)
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.32f), Color.Transparent), androidx.compose.ui.geometry.Offset(x, y), w * 0.45f),
                    radius = w * 0.45f, center = androidx.compose.ui.geometry.Offset(x, y), blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
            }
        }
        // Titel wandert langsam über den ganzen Bildschirm (nie an einer Stelle stehen)
        val px = 0.08f + 0.6f * (0.5f + 0.5f * kotlin.math.sin(sec * 0.07f))
        val py = 0.12f + 0.66f * (0.5f + 0.5f * kotlin.math.cos(sec * 0.05f))
        Column(Modifier.offset { androidx.compose.ui.unit.IntOffset((w * px).toInt(), (h * py).toInt()) }) {
            Text(PmMusic.title, color = Color.White.copy(alpha = 0.7f), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (PmMusic.artist.isNotBlank()) Text(PmMusic.artist, color = Color.White.copy(alpha = 0.45f), fontSize = 15.sp, maxLines = 1)
        }
    }
}

/** Vier Farben fürs Aurora-Licht: aus dem Cover gemittelt, sonst Orange, Pink, Blau, Grün. */
private fun auroraColors(cover: Bitmap?): List<Color> {
    val fallback = listOf(Color(0xFFF5A623), Color(0xFFD6537E), Color(0xFF378ADD), Color(0xFF1D9E75))
    val b = cover ?: return fallback
    return runCatching {
        val s = Bitmap.createScaledBitmap(b, 2, 2, true)
        listOf(s.getPixel(0, 0), s.getPixel(1, 0), s.getPixel(0, 1), s.getPixel(1, 1)).map { p ->
            val c = Color(p)
            // zu dunkle Coverfarben aufhellen, damit das Licht sichtbar bleibt
            val m = maxOf(c.red, c.green, c.blue).coerceAtLeast(0.01f); val k = (0.85f / m).coerceAtMost(3f)
            Color((c.red * k).coerceAtMost(1f), (c.green * k).coerceAtMost(1f), (c.blue * k).coerceAtMost(1f))
        }
    }.getOrDefault(fallback)
}

@Composable
private fun MusicButton(icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, big: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val size = if (big) 56.dp else 42.dp
    Box(modifier.size(size).clip(CircleShape).background(if (focused) Color.White else if (big) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.1f))
        .clickable(interactionSource = interaction, indication = null, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (focused || big) Color(0xFF111111) else if (on) MediaUi.Orange else Color.White, modifier = Modifier.size(if (big) 28.dp else 22.dp))
    }
}

/** Kleine Leiste unten, solange Musik läuft und die große Ansicht zu ist. OK öffnet die Ansicht. */
@Composable
fun MusicBar(modifier: Modifier = Modifier, onOpen: () -> Unit) {
    if (!PmMusic.active) return
    LaunchedEffect(PmMusic.index) { while (true) { PmMusic.poll(); delay(1000) } }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(modifier.width(420.dp).height(54.dp).clip(RoundedCornerShape(16.dp))
        .background(if (focused) Color.White.copy(alpha = 0.92f) else Color(0xFF0E171E).copy(alpha = 0.88f))
        .clickable(interactionSource = interaction, indication = null, onClick = onOpen).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
            val c = PmMusic.cover
            if (c != null) Image(c.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Outlined.MusicNote, null, tint = MediaUi.Orange, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            val tc = if (focused) Color(0xFF111111) else Color.White
            Text(PmMusic.title, color = tc, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(PmMusic.artist.ifBlank { null }, if (PmMusic.playing) null else tr("Pause")).joinToString(" · ").ifBlank { mmss(PmMusic.position) },
                color = tc.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1)
        }
        Icon(if (PmMusic.playing) Icons.Outlined.GraphicEq else Icons.Outlined.Pause, null, tint = MediaUi.Orange, modifier = Modifier.size(20.dp))
    }
}
