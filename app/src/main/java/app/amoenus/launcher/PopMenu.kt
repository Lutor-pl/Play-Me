// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text

/** Schrift der Menüs (Figtree, SIL Open Font License – Lizenz unter assets/licenses). */
val Figtree = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_medium, FontWeight.Medium),
    Font(R.font.figtree_semibold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold),
)

/** Gestaltung der Player-Fenster: fast schwarzes Nachtblau, helle Kapsel für die Auswahl, Häkchen für Aktives. */
object Pop {
    val Bg = Color(0xF50A1120)
    val Card = Color(0xFF111B30)
    val Focus = Color(0xFFDCE9F5)
    val FocusText = Color(0xFF0A1120)
    val Dim = Color(0xFF8D98A8)
    val DimOnFocus = Color(0xFF3D4A5C)
    val Gold = Color(0xFFF2B233)
    val Line = Color(0xFF24304A)
    val Off = Color(0xFF5C6678)
    val Width = 300.dp
    val Shape = RoundedCornerShape(24.dp)
}

/** Fenster eines Menüs; bei langer Liste blättert es mit (die gewählte Zeile bleibt sichtbar). */
@Composable
fun PopPanel(modifier: Modifier = Modifier, maxHeight: Dp = 420.dp, content: @Composable ColumnScope.() -> Unit) {
    // Weich aufgehen: leicht vergrößern und einblenden
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(200)) }
    Column(
        modifier.width(Pop.Width)
            .graphicsLayer { alpha = a.value; val s = 0.96f + 0.04f * a.value; scaleX = s; scaleY = s; translationY = (1f - a.value) * 18f }
            .background(Pop.Bg, Pop.Shape).trapFocus().padding(10.dp)
            .heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
        content = content,
    )
}

/** Kopfzeile einer Unterebene: Titel mit ⌄ – OK führt eine Ebene zurück. */
@Composable
fun PopHeader(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    if (onBack == null) {
        Text(title, color = Color.White, fontFamily = Figtree, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 6.dp))
        return
    }
    PopRow(title, onBack, modifier, bold = true, trailingIcon = Icons.Outlined.KeyboardArrowDown)
}

@Composable
fun PopNote(text: String) {
    Text(text, color = Pop.Dim, fontFamily = Figtree, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp))
}

@Composable
fun PopLine() {
    Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(Pop.Line))
}

/**
 * Zeile: Titel, klein darunter der Wert; rechts ✓ (aktiv) oder › (nächste Ebene). [gold] = Schalter, der an ist.
 * Die Fernbedienung zeigt sich als helle Kapsel.
 */
@Composable
fun PopRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    checked: Boolean = false,
    chevron: Boolean = false,
    gold: Boolean = false,
    enabled: Boolean = true,
    bold: Boolean = false,
    leading: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    onFocus: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus?.invoke() }
    val fg = when { focused -> Pop.FocusText; !enabled -> Pop.Off; gold -> Pop.Gold; else -> Color.White }
    Row(
        modifier.fillMaxWidth()
            .background(if (focused) Pop.Focus else Color.Transparent, RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = null) { if (enabled) onClick() }
            .padding(horizontal = 14.dp, vertical = if (subtitle != null) 7.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { Icon(leading, null, tint = fg, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, color = fg, fontFamily = Figtree, fontSize = 15.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = if (focused) Pop.DimOnFocus else Pop.Dim, fontFamily = Figtree, fontSize = 12.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val icon = trailingIcon ?: if (checked) Icons.Outlined.Check else if (chevron) Icons.AutoMirrored.Outlined.KeyboardArrowRight else null
        // Häkchen immer in der Akzentfarbe (außer auf der hellen Kapsel)
        if (icon != null) { Spacer(Modifier.width(8.dp)); Icon(icon, null, tint = if (checked && !focused && enabled) Pop.Gold else fg, modifier = Modifier.size(20.dp)) }
    }
}

/** Regler-Zeile: ◀ ▶ ändert sofort, OK schließt. */
@Composable
fun PopSlider(title: String, value: String, onStep: (Int) -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fg = if (focused) Pop.FocusText else if (active) Pop.Gold else Color.White
    Row(
        modifier.fillMaxWidth()
            .background(if (focused) Pop.Focus else Color.Transparent, RoundedCornerShape(16.dp))
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) { Key.DirectionLeft -> { onStep(-1); true }; Key.DirectionRight -> { onStep(1); true }; else -> false }
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = fg, fontFamily = Figtree, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text("◀  $value  ▶", color = fg, fontFamily = Figtree, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Symbol in der Leiste: fein, mit kleinem Akzent in der Häkchen-Farbe; mit der Fernbedienung ein heller Kreis. */
@Composable
fun BarIcon(glyph: MediaGlyph, onClick: () -> Unit, modifier: Modifier = Modifier, highlight: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val on = focused || highlight
    Box(
        modifier.size(40.dp)
            .background(if (on) Pop.Focus else Color.Transparent, CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { MediaIcon(glyph, if (on) Pop.FocusText else Color.White, Modifier.size(22.dp), accent = if (on) Color(0xFFB07A10) else Pop.Gold) }
}

/** Grundschrift Figtree für eine ganze Oberfläche (Launcher, Mediatheken, Player). */
@Composable
fun FigtreeText(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.tv.material3.LocalTextStyle provides androidx.tv.material3.LocalTextStyle.current.copy(fontFamily = Figtree),
        content = content,
    )
}
