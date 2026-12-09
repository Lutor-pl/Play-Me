// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.composed
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.getValue
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text

/**
 * Fenster/Menü hält den Fokus: Mit den Pfeiltasten kommt man nicht aus Versehen hinaus (nur mit Zurück).
 * Reihenfolge wichtig: focusProperties vor focusGroup sperrt nur das Verlassen der ganzen Gruppe.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.trapFocus(): Modifier = this
    .focusProperties {
        @Suppress("DEPRECATION")
        exit = { androidx.compose.ui.focus.FocusRequester.Cancel }
    }
    .focusGroup()

/** Farben und Formen der Mediatheken-Oberfläche (Amoenus-Glas). */
object MediaUi {
    val Focus = Color(0xFFF2F3F5)
    val FocusText = Color(0xFF16181C)
    val Soft = Color(0xFFD9DCE0)
    val Dim = Color(0xFF969CA4)
    val Orange = Glass.PlexOrange
    val Bg = Color(0xFF12161C)
    val Chip = RoundedCornerShape(12.dp)
    val Card = RoundedCornerShape(10.dp)
    val Panel = RoundedCornerShape(18.dp)
}

/**
 * Glasfläche über dem weichen Hintergrund: heller Schleier, Glanz von oben, helle Kante.
 * (Die Mediatheken haben ihren eigenen, bereits unscharfen Hintergrund – keine Bildschirmaufnahme nötig.)
 */
fun Modifier.mediaGlass(shape: Shape = MediaUi.Panel, strength: Float = 1f): Modifier = this
    .clip(shape)
    .drawBehind {
        drawRect(Color.White.copy(alpha = 0.11f * strength))
        drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.10f * strength), 0.4f to Color.Transparent))
    }
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.40f), Color.White.copy(alpha = 0.12f))), shape)

/** Rauchglas für die Bedienleiste im Player: dunkel getönt, der Film schimmert nur noch ruhig durch. */
fun Modifier.smokeGlass(shape: Shape = MediaUi.Panel, density: Float = 0.56f): Modifier = this
    .clip(shape)
    .drawBehind {
        drawRect(Color(0xFF0A0D11).copy(alpha = density))
        drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.10f), 0.4f to Color.White.copy(alpha = 0.03f)))
    }
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.10f))), shape)

/**
 * Mattglas wie die Fenster des Launchers: weichgezeichnetes Bild dahinter, heller Schleier, Glanz von oben, helle
 * Glaskante. Ohne Aufnahme (z. B. über laufendem Video) durchscheinendes Graphit mit demselben Schleier und Rand.
 */
fun Modifier.frosted(shape: Shape): Modifier = composed {
    if (Backdrop.image != null && !LocalPlainGlass.current) glass(shape)
    else this.clip(shape)
        .drawBehind {
            drawRect(Glass.Graphite.copy(alpha = 0.62f))
            drawRect(Color.White.copy(alpha = 0.12f))
            drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.40f to Color.Transparent))
        }
        .border(1.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.14f))), shape)
}

/**
 * Im Launcher gehört die Aufnahme für das Mattglas zur Startseite des Launchers und passt nicht zu einem Fenster der
 * Mediatheken (helle, falsche Farben, Schrift unlesbar) – dort daher immer das durchscheinende Graphit.
 */
val LocalPlainGlass = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Rauchglas über laufendem Film: dunkel getönt und durchsichtig (Android 11 kann Video dahinter nicht weichzeichnen),
 * oben etwas heller, feine Kante. Für Datenfluss-Fenster und Bedienleiste im Player.
 */
fun Modifier.smokyGlass(shape: Shape): Modifier = this
    .background(Brush.verticalGradient(listOf(Color(0xFF15181D).copy(alpha = 0.62f), Color(0xFF0B0D10).copy(alpha = 0.70f))), shape)
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))), shape)

/** Ausgewählt wie die Zeilen im Launcher: fast weiß, leicht größer. */
fun Modifier.glassFocus(focused: Boolean, shape: Shape): Modifier = composed {
    // Ohne Rahmen und ohne Lichthof – wie die ausgewählte Zeile in den Fenstern des Launchers
    val t by androidx.compose.animation.core.animateFloatAsState(if (focused) 1f else 0f, androidx.compose.animation.core.tween(150), label = "gf")
    this.graphicsLayer { val sc = 1f + 0.02f * t; scaleX = sc; scaleY = sc }
        .background(Color(0xFFF2F3F5).copy(alpha = 0.95f * t), shape)
        .clip(shape)
}

/**
 * OK kurz drücken = [onClick], OK gedrückt halten ([holdMs]) = [onLong] (z. B. Fenster mit Ansehen, Watchlist, Dateiinfo).
 * Fängt OK selbst ab, damit nach dem langen Druck nicht zusätzlich der normale Klick ausgelöst wird.
 */
fun Modifier.holdOk(onClick: () -> Unit, onLong: (() -> Unit)?, holdMs: Long = 1000): Modifier = if (onLong == null) this else composed {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val job = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val fired = remember { booleanArrayOf(false) }
    this.onPreviewKeyEvent { e ->
        if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onPreviewKeyEvent false
        val ne = e.nativeKeyEvent
        val held = ne.eventTime - ne.downTime >= holdMs
        when (e.type) {
            KeyEventType.KeyDown -> when {
                // Gehaltene Taste: das System schickt wiederholte KeyDown – nach [holdMs] das Fenster öffnen
                held && !fired[0] -> { job[0]?.cancel(); job[0] = null; fired[0] = true; onLong() }
                job[0] == null && !fired[0] -> job[0] = scope.launch { kotlinx.coroutines.delay(holdMs); if (!fired[0]) { fired[0] = true; onLong() } }
            }
            KeyEventType.KeyUp -> {
                job[0]?.cancel(); job[0] = null
                if (!fired[0]) { if (held) onLong() else onClick() }
                fired[0] = false
            }
        }
        true
    }
}

/**
 * Ziel für ▲ ▼ ◀ ▶, das weiß, ob es gerade auf dem Bildschirm hängt. Ein FocusRequester ohne Element (z. B. eine Reihe,
 * die gerade neu lädt) bringt Compose beim Tastendruck zum Absturz – dann gilt die normale Richtung.
 */
class SafeFocus {
    val req = FocusRequester()
    var attached by androidx.compose.runtime.mutableStateOf(false)
    val target: FocusRequester get() = if (attached) req else FocusRequester.Default
}

fun Modifier.safeFocus(f: SafeFocus): Modifier = composed {
    androidx.compose.runtime.DisposableEffect(f) { f.attached = true; onDispose { f.attached = false } }
    this.focusRequester(f.req)
}

/** Fenstertitel wie im Launcher: fett, mit Schatten, darunter eine Trennlinie. */
@Composable
fun FrostTitle(title: String, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null,
               trailing: (@Composable () -> Unit)? = null, center: Boolean = false) {
    Column(modifier) {
        Row(if (center) Modifier.fillMaxWidth() else Modifier, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start) {
            leading?.invoke()
            Text(title, fontSize = Glass.TitleSize, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp),
                style = androidx.compose.ui.text.TextStyle(letterSpacing = 0.5.sp, shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(0f, 2f), 10f)))
            trailing?.invoke()
        }
        GlassDivider(Modifier.padding(top = 4.dp, bottom = 4.dp))
    }
}

/** Glasknopf: ausgewählt fast weiß mit dunkler Schrift (wie „Aktualisieren“ und die Fenster-Zeilen). */
@Composable
fun GlassChip(
    text: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    height: Dp = 34.dp,
    fontSize: Float = 13f,
    /** Kreis statt Pille (z. B. Staffelnummer) */
    round: Boolean = false,
    /** Beschreibung für Knöpfe ohne Text (Bedienungshilfen, Tests) */
    description: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when { focused -> MediaUi.Focus; selected -> Color.White.copy(alpha = 0.26f); else -> Color.White.copy(alpha = 0.12f) }
    val fg = if (focused) MediaUi.FocusText else Color.White
    Row(
        modifier
            .height(height)
            // Füllung direkt als Form malen statt zuschneiden – der Zuschnitt fällt auf manchen Fernsehern aus,
            // dann wäre die Füllung eckig
            .background(bg, RoundedCornerShape(height / 2))
            .border(1.dp, if (focused) MediaUi.Focus else Color.White.copy(alpha = 0.28f), RoundedCornerShape(height / 2))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = if (text == null || round) 0.dp else 14.dp)
            .then(if (text == null || round) Modifier.width(height) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size((height.value * 0.5f).dp))
        if (text != null) {
            if (icon != null) Spacer(Modifier.width(7.dp))
            Text(text, color = fg, fontSize = fontSize.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** Ladekreis in Plex-Orange. */
@Composable
fun MediaSpinner(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "a")
    Canvas(modifier.size(size)) {
        drawArc(MediaUi.Orange, angle, 270f, false, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Dünner Fortschrittsbalken (orange auf dunklem Grund). */
@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier, color: Color = MediaUi.Orange) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(color))
    }
}

/** Bild vom Plex-Server mit sanftem Einblenden. */
@Composable
fun PlexImage(
    images: ImageSource,
    path: String?,
    w: Int,
    h: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: Color = Color.White.copy(alpha = 0.07f),
) {
    val bmp by produceState<Bitmap?>(images.cached(path, w, h), path, w, h) {
        if (value != null || path == null) return@produceState
        // Bis zu drei Versuche mit kurzer Pause, falls der Server gerade nicht liefert
        for (attempt in 0 until 3) {
            images.load(path, w, h)?.let { value = it; return@produceState }
            kotlinx.coroutines.delay(1500L * (attempt + 1))
        }
    }
    Box(modifier.background(placeholder)) {
        Crossfade(bmp, animationSpec = tween(250), label = "img") { b ->
            if (b != null) Image(b.asImageBitmap(), null, contentScale = contentScale, filterQuality = FilterQuality.Low, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Kleines Technik-Abzeichen („4K“, „HDR10“, „Dolby Digital+ 5.1“ …). */
@Composable
fun TechBadge(text: String) {
    Text(text, color = MediaUi.Soft, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
}

/** Kleiner Schriftzug über Titeln („SERIE · 3 STAFFELN“). */
@Composable
fun Kicker(text: String, color: Color = MediaUi.Orange) {
    Text(text.uppercase(I18n.locale), style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = color), maxLines = 1, overflow = TextOverflow.Ellipsis)
}


/** Weicher Bildschirm-Hintergrund aus einem (klein geladenen, dadurch unscharfen) Bild. */
@Composable
fun SoftBackdrop(images: ImageSource, path: String?, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(MediaUi.Bg)) {
        if (AmbientLight.on()) {
            // Ambilight: weiche Farbpunkte aus dem Bild füllen den ganzen Hintergrund (siehe AmbientLight)
            AmbientGlow(images, path)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.20f)))
            // Links bleibt es dunkler, damit Titel und Text gut lesbar sind
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.50f), 0.5f to Color.Transparent)))
        } else {
            if (path != null && !path.startsWith(AmbientLight.MOSAIC)) PlexImage(images, path, 96, 54, Modifier.fillMaxSize(), placeholder = Color.Transparent)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), center = Offset(size.width * 0.7f, size.height * 0.2f), radius = size.width * 0.9f))
        })
    }
}

/** Wie [trapFocus], aber ▶ darf hinaus (Seitenfenster: rechts geht es zurück zum Inhalt). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.trapFocusExceptRight(): Modifier = this
    .focusProperties {
        @Suppress("DEPRECATION")
        exit = { if (it == androidx.compose.ui.focus.FocusDirection.Right) androidx.compose.ui.focus.FocusRequester.Default else androidx.compose.ui.focus.FocusRequester.Cancel }
    }
    .focusGroup()


/**
 * Hintergrund aus zwei Schichten, gerechnet in ein winziges Farbfeld (64 × 36), auf dem Bildschirm weich
 * hochgezogen – ein einziges Bild, das schafft auch die Mi Box:
 *  1. Grundton wie bei Plex („UltraBlur“): 4 Eckfarben aus dem Bild füllen ruhig den ganzen Bildschirm.
 *  2. Ambilight am Bild: Nahe dem großen Bild oben rechts (64 % hoch, 16:9) nimmt der Hintergrund die echten
 *     Randfarben des Bildes auf; das Licht läuft nach außen weich aus und geht in den Grundton über.
 * Beim Wechsel blendet alles gleichzeitig über, ohne Kante; direkt am Bild etwas früher, ganz außen etwas später
 * (das Licht scheint vom Bild aus aufzublühen).
 *
 * Ein Pfad „mosaic:a|b|c…“ steht für ein Raster vieler Poster (Mediathek, Kategorien, Alle anzeigen): Dort nur der
 * Grundton, einmal aus allen sichtbaren Postern – er bleibt, bis man die Seite verlässt.
 */
internal object AmbientLight {
    @Volatile var enabled = true
    private const val FW = 64; private const val FH = 36
    private const val LEFT = 1f - 0.64f; private const val BOTTOM = 0.64f
    const val MOSAIC = "mosaic:"
    private const val MOSAIC_COLS = 7; private const val MOSAIC_ROWS = 3

    /** Aus mit `adb shell setprop debug.amoenus.ambient 0`. */
    private fun mode(): String = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java).invoke(null, "debug.amoenus.ambient", "") as String
    }.getOrDefault("")
    fun on() = enabled && mode() != "0"

    /** Abstand jeder Stelle vom Bild (0 = im Bild), in Bildschirmhöhen – für Licht und Aufblühen. */
    private val dist = FloatArray(FW * FH) { i ->
        val u = (i % FW + 0.5f) / FW; val v = (i / FW + 0.5f) / FH
        kotlin.math.hypot((u - u.coerceIn(LEFT, 1f)) * 16f / 9f, v - v.coerceIn(0f, BOTTOM))
    }

    /** Lädt das Bild – bei einem Mosaik die Poster klein nebeneinander in ein Bild. */
    suspend fun source(images: ImageSource, path: String): Bitmap? {
        if (!path.startsWith(MOSAIC)) return images.cached(path, 96, 54) ?: images.load(path, 96, 54)
        val posters = path.removePrefix(MOSAIC).split('|').filter { it.isNotEmpty() }.take(MOSAIC_COLS * MOSAIC_ROWS)
        if (posters.isEmpty()) return null
        val cw = 16; val ch = 24
        val out = Bitmap.createBitmap(MOSAIC_COLS * cw, MOSAIC_ROWS * ch, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out); val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        posters.forEachIndexed { i, p ->
            val b = images.cached(p, 240, 360) ?: images.load(p, 240, 360) ?: return@forEachIndexed
            val x = (i % MOSAIC_COLS) * cw; val y = (i / MOSAIC_COLS) * ch
            c.drawBitmap(b, null, android.graphics.Rect(x, y, x + cw, y + ch), paint)
        }
        return out
    }

    private fun vivid(r: Float, g: Float, b: Float, k: Float): Triple<Float, Float, Float> {
        val l = (r + g + b) / 3f
        return Triple((l + (r - l) * k).coerceIn(0f, 1f), (l + (g - l) * k).coerceIn(0f, 1f), (l + (b - l) * k).coerceIn(0f, 1f))
    }

    /** Fertiges Farbfeld (r, g, b je Stelle) für ein Bild. */
    fun field(src: Bitmap, mosaic: Boolean): FloatArray {
        val sw = src.width; val sh = src.height
        val px = IntArray(sw * sh).also { src.getPixels(it, 0, sw, 0, 0, sw, sh) }
        fun ch(c: Int, o: Int) = ((c shr (16 - 8 * o)) and 0xFF) / 255f
        // 1. Vier Eckfarben: Mittelwert je Bildviertel, etwas kräftiger
        val corner = FloatArray(12)
        for (q in 0 until 4) {
            val x0 = (q % 2) * sw / 2; val y0 = (q / 2) * sh / 2
            var r = 0f; var g = 0f; var b = 0f; var n = 0
            for (y in y0 until y0 + sh / 2) for (x in x0 until x0 + sw / 2) { val c = px[y * sw + x]; r += ch(c, 0); g += ch(c, 1); b += ch(c, 2); n++ }
            n = n.coerceAtLeast(1)
            val (vr, vg, vb) = vivid(r / n, g / n, b / n, 1.5f)
            corner[q * 3] = vr; corner[q * 3 + 1] = vg; corner[q * 3 + 2] = vb
        }
        val out = FloatArray(FW * FH * 3)
        val edge = FloatArray(FW * FH * 3)
        for (i in 0 until FW * FH) {
            val u = (i % FW + 0.5f) / FW; val v = (i / FW + 0.5f) / FH
            val fx = u * u * (3 - 2 * u); val fy = v * v * (3 - 2 * v)
            for (o in 0..2) {
                val top = corner[o] + (corner[3 + o] - corner[o]) * fx
                val bot = corner[6 + o] + (corner[9 + o] - corner[6 + o]) * fx
                out[i * 3 + o] = top + (bot - top) * fy
            }
            if (!mosaic) {
                // 2. Randfarbe des Bildes an der nächsten Stelle (leicht nach innen versetzt)
                val su = ((u.coerceIn(LEFT, 1f) - LEFT) / (1f - LEFT)).coerceIn(0.04f, 0.96f)
                val sv = (v.coerceIn(0f, BOTTOM) / BOTTOM).coerceIn(0.04f, 0.96f)
                val c = px[(sv * (sh - 1)).toInt() * sw + (su * (sw - 1)).toInt()]
                val (vr, vg, vb) = vivid(ch(c, 0), ch(c, 1), ch(c, 2), 1.45f)
                edge[i * 3] = vr; edge[i * 3 + 1] = vg; edge[i * 3 + 2] = vb
            }
        }
        if (!mosaic) {
            repeat(3) { blur(edge) }
            // Licht am Bild, nach etwa einem Drittel des Bildschirms ganz im Grundton
            for (i in 0 until FW * FH) {
                val w = 1f / (1f + (dist[i] / 0.20f) * (dist[i] / 0.20f))
                for (o in 0..2) out[i * 3 + o] = out[i * 3 + o] * (1 - w) + edge[i * 3 + o] * w
            }
        }
        return out
    }

    /** Kastenfilter (Radius 3) waagrecht und senkrecht über ein rgb-Feld, Ränder geklemmt. */
    private fun blur(a: FloatArray) {
        val t = FloatArray(a.size); val rad = 3; val n = 2 * rad + 1
        for (y in 0 until FH) for (x in 0 until FW) for (o in 0..2) {
            var s = 0f; for (k in -rad..rad) s += a[(y * FW + (x + k).coerceIn(0, FW - 1)) * 3 + o]; t[(y * FW + x) * 3 + o] = s / n
        }
        for (y in 0 until FH) for (x in 0 until FW) for (o in 0..2) {
            var s = 0f; for (k in -rad..rad) s += t[((y + k).coerceIn(0, FH - 1) * FW + x) * 3 + o]; a[(y * FW + x) * 3 + o] = s / n
        }
    }

    /** Mischt altes und neues Feld je Bild der Überblendung in eine wiederverwendete kleine Bitmap. */
    class Mixer {
        var path: String? = null; private set
        private var from: FloatArray? = null; private var to: FloatArray? = null
        private val now = FloatArray(FW * FH * 3)
        private var hasNow = false
        private val out = IntArray(FW * FH)
        private val bmp: Bitmap = Bitmap.createBitmap(FW, FH, Bitmap.Config.ARGB_8888)
        private var lastP = -1f

        fun start(p: String?, f: FloatArray?) {
            path = p
            // Läuft noch ein Wechsel, startet der neue vom momentanen Stand – kein Sprung
            from = if (hasNow) now.copyOf() else FloatArray(FW * FH * 3)
            to = f ?: FloatArray(FW * FH * 3); lastP = -1f
        }

        fun frame(p: Float): Bitmap? {
            val a = from ?: return null; val b = to ?: return null
            if (p == lastP) return bmp
            lastP = p
            for (i in 0 until FW * FH) {
                // Am Bild zuerst, ganz außen bis zu 0,2 s später (bei 0,7 s Dauer); weich, ohne Kante
                val delay = (dist[i] / 1.2f).coerceAtMost(1f) * 0.28f
                val t0 = ((p - delay) / (1f - delay)).coerceIn(0f, 1f)
                val t = t0 * t0 * (3f - 2f * t0)
                val k = i * 3
                for (o in 0..2) now[k + o] = a[k + o] + (b[k + o] - a[k + o]) * t
                out[i] = android.graphics.Color.rgb((now[k] * 255f).toInt().coerceIn(0, 255), (now[k + 1] * 255f).toInt().coerceIn(0, 255), (now[k + 2] * 255f).toInt().coerceIn(0, 255))
            }
            hasNow = true
            bmp.setPixels(out, 0, FW, 0, 0, FW, FH)
            return bmp
        }
    }
}

/** Zeichnet den Hintergrund; beim Wechsel blendet er in 0,7 s über (am Bild zuerst). */
@Composable
private fun AmbientGlow(images: ImageSource, path: String?) {
    val st = androidx.compose.runtime.remember { AmbientLight.Mixer() }
    val fade = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }
    androidx.compose.runtime.LaunchedEffect(path) {
        if (path == st.path) return@LaunchedEffect
        val src = path?.let { AmbientLight.source(images, it) }
        val mosaic = path?.startsWith(AmbientLight.MOSAIC) == true
        val f = src?.let { b -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { AmbientLight.field(b, mosaic) } }
        st.frame(fade.value)
        st.start(path, f)
        fade.snapTo(0f)
        fade.animateTo(1f, tween(700, easing = androidx.compose.animation.core.LinearEasing))
    }
    val paint = androidx.compose.runtime.remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val bmp = st.frame(fade.value) ?: return@Canvas
        drawIntoCanvas { c -> c.nativeCanvas.drawBitmap(bmp, null, android.graphics.RectF(0f, 0f, size.width, size.height), paint) }
    }
}


/**
 * Schriftzug-Logo statt Titeltext (wie in der Plex-App): erscheint, sobald geladen, sonst bleibt [text].
 * Höchstens [maxH] hoch und [maxW] breit (so breit wie die Textspalte), Seitenverhältnis des Logos, linksbündig –
 * ein sehr breites Logo wird flacher, aber nie breiter als der Text darunter.
 */
@Composable
fun LogoTitle(key: Any?, title: String, cached: Bitmap?, load: suspend () -> Bitmap?, maxW: Dp = 400.dp, maxH: Dp = 64.dp,
              modifier: Modifier = Modifier, text: @Composable () -> Unit) {
    var bmp by remember(key) { androidx.compose.runtime.mutableStateOf(cached) }
    androidx.compose.runtime.LaunchedEffect(key) { if (bmp == null) bmp = runCatching { load() }.getOrNull() }
    Crossfade(bmp, animationSpec = tween(250), label = "logo", modifier = modifier) { b ->
        if (b == null || b.width == 0 || b.height == 0) text()
        else {
            val ar = b.width.toFloat() / b.height
            val w = minOf(maxW, maxH * ar); val h = w / ar
            Image(remember(b) { b.asImageBitmap() }, title, Modifier.padding(top = 4.dp, bottom = 2.dp).size(w, h),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit, alignment = Alignment.CenterStart)
        }
    }
}
