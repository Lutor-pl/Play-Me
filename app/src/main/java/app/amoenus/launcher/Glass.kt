// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.compose.ui.graphics.luminance
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/** Farben des Designs. */
object Glass {
    /** Fokus-Rahmen und Leuchten: sehr helles Blau. */
    val Accent = Color(0xFFBFEFFF)
    val Glow = Color(0xFF9FE4FF)
    /** Grundton aller Fenster und der Favoritenleiste: Graphit. */
    val Graphite = Color(0xFF2A2C30)
    val Line = Color(0xFF24304A)
    val TextDim = Color.White.copy(alpha = 0.72f)
    val PlexOrange = Color(0xFFE5A00D)

    /** Einheitliche Größen der Einstellungs-Fenster (30 % kleiner als zuvor). */
    val PanelWidth = 294.dp
    val TitleSize = 17.sp
    val RowTitle = 11.5.sp
    val RowSub = 9.sp
    val RowValue = 10.sp
    val IconBox = 28.dp
    val IconSize = 16.dp
}

/**
 * Fläche für Fenster auf einem eigenen, festen Hintergrund (z. B. Willkommensbildschirm über „Gletscher“):
 * dunkles Graphit. Alle Fenster über der Startseite nutzen dagegen [glass] (Mattglas).
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.window(shape: Shape, opaque: Float = 0.90f): Modifier = this
    .clip(shape)
    .background(Pop.Bg)

/** Heller Schleier für den Knopf „Aktualisieren“ auf der Startseite. */
fun Modifier.frostVeil(on: Boolean): Modifier = if (!on) this else drawBehind {
    drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.06f))))
}

/** Ausgewählte Zeile auf Mattglas: fast weiß mit dunkler Schrift. */

/**
 * „Lupe“ (intern waterdrop): Glanz von oben, Schatten nach unten, leichte Wölbung und etwas größer.
 * Ähnlich wie „Liquid Glass“, soweit Android 9 das zeichnen kann.
 */
/** Lupe um 7 % verstärkt (Menüs/Statusleiste und App-Kacheln). */
private const val BOOST = 1.07f

fun Modifier.waterdrop(active: Boolean, shape: Shape, strength: Float = 1f): Modifier = composed {
    val t by animateFloatAsState(if (active) 1f else 0f, tween(220), label = "drop")
    val k = strength * BOOST
    this
        .graphicsLayer {
            val s = 1f + 0.05f * t * k
            scaleX = s; scaleY = s
            rotationX = -6f * t * k
            cameraDistance = 14f * density
        }
        .drawWithContent {
            drawContent()
            if (t > 0f) {
                drawRect(Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.42f * t * BOOST), 0.45f to Color.White.copy(alpha = 0.10f * t * BOOST),
                    0.75f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.18f * t * BOOST),
                ))
                drawRect(Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.30f * t * BOOST), Color.Transparent),
                    center = Offset(size.width * 0.5f, 0f), radius = size.width * 0.6f,
                ))
            }
        }
}

/** Fokussierbare Zeile in allen Menüs: Symbol, Text, rechts Wert, Schalter oder Pfeil. */
@Composable
fun GlassRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable BoxScope.() -> Unit)? = null,
    icon: ImageVector? = null,
    value: String? = null,
    subtitle: String? = null,
    chevron: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(17.dp)
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().okKeys(onClick, onLongClick),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            // Wie die Fenster im Player: Zeile ohne eigenen Kasten, Auswahl = helle Kapsel mit dunkler Schrift
            containerColor = Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Pop.Focus,
            focusedContentColor = Pop.FocusText,
            pressedContainerColor = Pop.Focus.copy(alpha = 0.85f),
            pressedContentColor = Pop.FocusText,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Pop.Off,
        ),
        border = ClickableSurfaceDefaults.border(),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        glow = ClickableSurfaceDefaults.glow(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            when {
                leading != null -> Box(Modifier.size(Glass.IconBox), contentAlignment = Alignment.Center, content = leading)
                icon != null -> IconBox(icon)
            }
            Box(Modifier.padding(start = if (leading != null || icon != null) 10.dp else 3.dp).weight(1f)) {
                Column {
                    // Schrift wie im Launcher (Abstand 0,5) – fest gesetzt, damit die Fenster der Mediatheken und des
                    // Players genauso aussehen; enge Zeilen, falls ein langer Text umbricht
                    Text(title, fontFamily = Figtree, fontSize = Glass.RowTitle, fontWeight = FontWeight.Medium, lineHeight = 15.sp,
                        onTextLayout = { r -> TextFit.log?.let { if (r.lineCount > 1) it += title } })
                    if (subtitle != null) Text(subtitle, fontFamily = Figtree, fontSize = Glass.RowSub, color = LocalContentColor.current.copy(alpha = 0.68f), lineHeight = 11.sp)
                }
            }
            if (value != null) Text(value, fontFamily = Figtree, fontSize = Glass.RowValue, color = LocalContentColor.current.copy(alpha = 0.68f),
                onTextLayout = { r -> TextFit.log?.let { if (r.lineCount > 1 || r.hasVisualOverflow) it += "$title → $value" } })
            trailing?.invoke(this)
            if (chevron) Icon(Icons.Filled.ChevronRight, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(17.dp))
        }
    }
}

@Composable
fun IconBox(icon: ImageVector, size: Dp = Glass.IconBox) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(LocalContentColor.current.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        // Feine Symbole mit kleinem Akzent in der Häkchen-Farbe (auf der hellen Kapsel dunkles Gold), sonst Material
        val c = LocalContentColor.current
        val glyph = launcherGlyph(icon)
        if (glyph != null) MediaIcon(glyph, c, Modifier.size(Glass.IconSize + 2.dp), accent = if (c.luminance() > 0.5f) Pop.Gold else Color(0xFF9A6B00))
        else Icon(icon, contentDescription = null, tint = c, modifier = Modifier.size(Glass.IconSize))
    }
}

@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 7.dp).height(1.dp).background(Glass.Line))
}

/** Schalter wie im Player: an = Häkchen (gold; auf der hellen Kapsel dunkel), aus = nichts. */
@Composable
fun GlassSwitch(on: Boolean) {
    val c = LocalContentColor.current
    val tint = if (c.luminance() > 0.5f) Pop.Gold else c
    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
        if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** Aktive Auswahl wie im Player: Häkchen rechts. */
@Composable
fun CheckMark(selected: Boolean) {
    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
        val c = LocalContentColor.current
        if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = if (c.luminance() > 0.5f) Pop.Gold else c, modifier = Modifier.size(20.dp))
    }
}

/** Knopf im Fenster-Design (Verbinden, Abbrechen, Aktualisieren …). */
@Composable
fun GlassButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, icon: ImageVector? = null, enabled: Boolean = true, styled: Boolean = false, danger: Boolean = false) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            // styled (Aktualisieren bei Plex): heller Schleier
            containerColor = if (danger) Color(0xFFC0392B) else if (primary) Glass.PlexOrange else Color.White.copy(alpha = 0.08f),
            contentColor = if (primary) Color(0xFF111111) else Color.White,
            focusedContainerColor = if (danger) Color(0xFFE04A3A) else if (primary) Glass.PlexOrange else Color.White.copy(alpha = 0.28f),
            focusedContentColor = if (primary) Color(0xFF111111) else Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = if (primary) 0f else 0.5f)), shape = shape),
            focusedBorder = Border(BorderStroke(1.dp, Glass.Accent), shape = shape),
        ),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(Glass.Glow.copy(alpha = 0.55f), 10.dp)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.frostVeil(styled).padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(13.dp).padding(end = 2.dp))
            Text(text, style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = if (icon != null) 4.dp else 0.dp))
        }
    }
}

/** Texteingabe im Glas-Stil (öffnet die Bildschirmtastatur des Fernsehers). */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        interactionSource = interaction,
        textStyle = MaterialTheme.typography.titleMedium.copy(color = Color.White, fontSize = 12.sp),
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Glass.Accent),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier
            // ▲/▼ verlassen das Feld (das Textfeld würde sie sonst für den Cursor behalten – man käme nicht weg);
            // ◀/▶ bewegen weiter den Cursor im Text
            .onPreviewKeyEvent { e ->
                val dir = when (e.key) {
                    androidx.compose.ui.input.key.Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                    androidx.compose.ui.input.key.Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                    else -> return@onPreviewKeyEvent false
                }
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) focusManager.moveFocus(dir)
                true
            }
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = if (focused) 0.22f else 0.08f))
            .border(if (focused) 2.dp else 1.dp, if (focused) Glass.Accent else Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, fontSize = 12.sp, color = Glass.TextDim)
                inner()
            }
        },
    )
}


/** Nur für Tests: sammelt Zeilen-Texte, die nicht in eine Zeile passen (im Betrieb aus, kostet nichts). */
internal object TextFit { @Volatile var log: MutableList<String>? = null }
