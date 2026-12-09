// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalPizza
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** PayPal.me-Name für das Trinkgeld (GitHub-/APK-Version). */
private const val PAYPAL_ME = "lutorapps"

/** Aus dem Play Store installiert? Dann kein PayPal (Zahlungsrichtlinie von Google Play). */
fun installedFromPlayStore(context: Context): Boolean = runCatching {
    val pm = context.packageManager
    val installer = if (android.os.Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(context.packageName).installingPackageName
        else @Suppress("DEPRECATION") pm.getInstallerPackageName(context.packageName)
    installer == "com.android.vending"
}.getOrDefault(false)

fun paypalLink(euro: Int) = "https://paypal.me/$PAYPAL_ME/${euro}EUR"

/** QR-Code als Bild (weiß auf dunkel wäre schlechter lesbar: schwarz auf weiß, mit Rand). */
fun qrBitmap(text: String, size: Int = 512): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
    val px = IntArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}

private val InfoText = Color(0xFFB9C0C6)
private val Hint = Color(0xFFFFC37A)
private val Heart = Color(0xFFD4537E)

/** Einstellungen › Info: was Amoenus kann, dazu Trinkgeld (PayPal-QR-Code, nicht in der Play-Store-Version). */
@Composable
fun InfoPanel(versionName: String) {
    val context = LocalContext.current
    val fromPlay = remember { installedFromPlayStore(context) }
    var qrAmount by remember { mutableStateOf<Int?>(null) }
    var askAmount by remember { mutableStateOf(false) }
    val first = rememberFirstFocus()
    val back = LocalPanelBack.current
    // Nach dem Schließen eines Unterfensters zurück auf die Kachel, die es geöffnet hat
    val tile10 = remember { FocusRequester() }; val tile20 = remember { FocusRequester() }; val tileOwn = remember { FocusRequester() }
    var returnTo by remember { mutableStateOf<FocusRequester?>(null) }
    val dialogOpen = qrAmount != null || askAmount
    LaunchedEffect(dialogOpen) { if (!dialogOpen) returnTo?.let { r -> withFrameNanos { }; runCatching { r.requestFocus() } } }

    CompositionLocalProvider(LocalPanelBack provides { if (qrAmount != null) qrAmount = null else if (askAmount) askAmount = false else back() }) {
        CenterWindow(width = 800.dp, focusable = qrAmount == null && !askAmount) {
            Text(tr("Info"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            GlassDivider(Modifier.padding(top = 6.dp, bottom = 10.dp))
            Row(Modifier.fillMaxWidth()) {
                // ---------------- links: über Amoenus
                Column(Modifier.weight(1.1f).padding(end = 18.dp)) {
                    Text("Amoenus Launcher", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(tr("lateinisch für „lieblich, anmutig“") + "  ·  " + tr("Version") + " $versionName", fontSize = 9.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 2.dp))
                    Text(tr("Entwickelt von %s").format("Lutor"), fontSize = 9.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 1.dp))
                    Text(tr("Für alle, die mit ihrem Launcher unzufrieden sind."), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 12.dp))
                    Text(tr("Entstanden, weil mir die üblichen Startseiten zu voll, zu langsam und zu werbelastig waren: schön, einfach zu bedienen und nur das, was du wirklich schauen willst."),
                        fontSize = 9.5.sp, color = InfoText, lineHeight = 14.sp, modifier = Modifier.padding(top = 3.dp))
                    Text(tr("Mit besonderem Fokus auf Plex."), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Glass.PlexOrange, modifier = Modifier.padding(top = 10.dp))
                    Text(tr("Neue Filme und Serien groß auf der Startseite, Weiterschauen mit einem Druck auf OK – direkt an der richtigen Stelle."),
                        fontSize = 9.5.sp, color = InfoText, lineHeight = 14.sp, modifier = Modifier.padding(top = 3.dp))
                    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(
                            "Mediatheken mit eigenem Plex-Player",
                            "Amoenus Kino: Neu bei Plex und Plex Weiterschauen",
                            "Favoritenleiste mit 3 bis 8 Apps",
                            "Benutzerprofile für die ganze Familie, mit PIN",
                            "Eigene Fotos als Hintergrund (TV oder USB)",
                            "Wetter für heute und morgen",
                            "Eingänge wie HDMI und Antenne",
                            "Sechs Sprachen · ohne Werbung, ohne Datensammeln",
                        ).forEach { f ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(5.dp).clip(CircleShape).background(Glass.Accent))
                                Text(tr(f), fontSize = 10.sp, color = Color.White.copy(alpha = 0.88f), modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    Text(tr("Viel Freude beim Schauen!") + "   – Lutor", fontSize = 10.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 14.dp))
                }
                Box(Modifier.width(1.dp).height(330.dp).background(Color.White.copy(alpha = 0.15f)))
                // ---------------- rechts: Trinkgeld
                Column(Modifier.weight(1f).padding(start = 18.dp)) {
                    Text(tr("Trinkgeld geben"), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(tr("Amoenus ist kostenlos und bleibt es auch. Wenn er dir gefällt, freue ich mich über ein kleines Trinkgeld."),
                        fontSize = 9.5.sp, color = InfoText, lineHeight = 14.sp, modifier = Modifier.padding(top = 4.dp))
                    Column(Modifier.padding(top = 8.dp).fillMaxWidth().background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 7.dp)) {
                        Text(tr("Freiwillig – schaltet keine zusätzlichen Funktionen frei."), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Hint)
                        Text(tr("Alle Funktionen sind für alle gleich."), fontSize = 9.sp, color = InfoText)
                    }
                    if (fromPlay) {
                        Text(tr("Trinkgeld ist in dieser Version noch nicht verfügbar."), fontSize = 10.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 14.dp))
                        GlassButton(tr("Schließen"), back, Modifier.padding(top = 10.dp).focusRequester(first))
                    } else {
                        Text(tr("Per PayPal – QR-Code mit dem Handy scannen"), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Glass.TextDim, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TipTile("5 €", tr("ein Kaffee"), Icons.Outlined.LocalCafe, Glass.PlexOrange, { returnTo = first; qrAmount = 5 }, Modifier.weight(1f).focusRequester(first))
                            TipTile("10 €", tr("eine Pizza"), Icons.Outlined.LocalPizza, Color(0xFFD85A30), { returnTo = tile10; qrAmount = 10 }, Modifier.weight(1f).focusRequester(tile10))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            TipTile("20 €", tr("ein Kinoabend"), Icons.Outlined.Movie, Color(0xFF7F77DD), { returnTo = tile20; qrAmount = 20 }, Modifier.weight(1f).focusRequester(tile20))
                            TipTile(tr("Eigener Betrag"), tr("selbst eintragen"), Icons.Outlined.Edit, Glass.Accent, { returnTo = tileOwn; askAmount = true }, Modifier.weight(1f).focusRequester(tileOwn))
                        }
                        Text(tr("Bitte in PayPal „Freunde und Familie“ wählen."), fontSize = 9.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 10.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                        Icon(Icons.Outlined.Favorite, null, tint = Heart, modifier = Modifier.size(13.dp))
                        Text(tr("Danke, dass du Amoenus unterstützt!"), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Heart, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
        if (askAmount) AmountDialog(onDone = { askAmount = false; qrAmount = it }, onCancel = { askAmount = false })
        qrAmount?.let { QrDialog(it) { qrAmount = null } }
    }
}

@Composable
private fun TipTile(title: String, sub: String, icon: ImageVector, iconColor: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.10f), focusedContainerColor = Color(0xFFEBF0F3)),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, Glass.Accent), shape = shape)),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(Glass.Glow.copy(alpha = 0.5f), 10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = iconColor, modifier = Modifier.size(18.dp))
            Column(Modifier.padding(start = 8.dp)) {
                Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (focused) Color(0xFF14232B) else Color.White, maxLines = 1)
                Text(sub, fontSize = 8.5.sp, color = if (focused) Color(0xFF46555F) else Glass.TextDim, maxLines = 1)
            }
        }
    }
}

/** Eigener Betrag in Euro (1–999), Zifferntasten der Fernbedienung gehen auch. */
@Composable
private fun AmountDialog(onDone: (Int) -> Unit, onCancel: () -> Unit) {
    var value by remember { mutableStateOf("") }
    val first = rememberFirstFocus()
    fun type(d: Char) { if (value.length < 3 && !(value.isEmpty() && d == '0')) value += d }
    fun ok() { value.toIntOrNull()?.takeIf { it > 0 }?.let(onDone) }
    CompositionLocalProvider(LocalPanelBack provides onCancel) {
        CenterWindow(width = 260.dp) {
            Column(
                Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                    val code = e.nativeKeyEvent.keyCode
                    if (code in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9) {
                        if (e.type == KeyEventType.KeyDown) type('0' + (code - android.view.KeyEvent.KEYCODE_0)); true
                    } else false
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(tr("Eigener Betrag"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text((value.ifEmpty { "0" }) + " €", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = if (value.isEmpty()) Glass.TextDim else Color.White, modifier = Modifier.padding(vertical = 10.dp))
                listOf("123", "456", "789").forEachIndexed { r, digits ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        digits.forEachIndexed { c, d -> GlassButton(d.toString(), { type(d) }, (if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier).width(56.dp)) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton("⌫", { value = value.dropLast(1) }, Modifier.width(56.dp))
                    GlassButton("0", { type('0') }, Modifier.width(56.dp))
                    GlassButton("OK", { ok() }, Modifier.width(56.dp), primary = true)
                }
                GlassButton(tr("Abbrechen"), onCancel, Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** QR-Code zum PayPal.me-Link mit dem gewählten Betrag. */
@Composable
private fun QrDialog(euro: Int, onClose: () -> Unit) {
    val link = paypalLink(euro)
    val bmp = remember(link) { runCatching { qrBitmap(link) }.getOrNull() }
    val first = rememberFirstFocus()
    CompositionLocalProvider(LocalPanelBack provides onClose) {
        CenterWindow(width = 330.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("%d € Trinkgeld").format(euro), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(tr("Mit der Handy-Kamera scannen – PayPal öffnet sich mit dem Betrag."), fontSize = 9.sp, color = Glass.TextDim, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                Box(Modifier.padding(top = 12.dp).size(190.dp).clip(RoundedCornerShape(12.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                    bmp?.let { Image(it.asImageBitmap(), contentDescription = link, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize().padding(6.dp)) }
                }
                Text("paypal.me/$PAYPAL_ME", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(top = 10.dp))
                Text(tr("Bitte in PayPal „Freunde und Familie“ wählen."), fontSize = 9.sp, color = Hint, modifier = Modifier.padding(top = 6.dp))
                Text(tr("Freiwillig – schaltet keine zusätzlichen Funktionen frei."), fontSize = 8.5.sp, color = Glass.TextDim, modifier = Modifier.padding(top = 2.dp))
                GlassButton(tr("Schließen"), onClose, Modifier.padding(top = 12.dp).focusRequester(first))
            }
        }
    }
}
