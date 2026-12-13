// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/** false, solange der Launcher im Hintergrund ist: Kacheln geben dann ihre Bilder frei. */
val LocalArtworkEnabled = compositionLocalOf { true }

class ArtworkSource(val repo: AppRepository, val cache: ArtworkCache, val disk: DiskArtwork? = null)
val LocalArtworkSource = compositionLocalOf<ArtworkSource> { error("ArtworkSource fehlt") }

@Composable
fun AppCard(
    app: AppEntry,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = LocalArtworkEnabled.current
    val source = LocalArtworkSource.current
    val look = LocalLook.current
    val mono = look.monochrome
    val key = (if (mono) "mono:" else "") + app.packageName
    val artwork by produceState(
        initialValue = if (enabled) source.cache.get(key) else null,
        key, enabled,
    ) {
        value = if (!enabled) null else source.cache.get(key)
            ?: withContext(Dispatchers.IO) {
                source.disk?.load(key, app.packageName) ?: run {
                    val a = source.repo.loadArtwork(app) ?: return@withContext null
                    (if (!mono) a else {
                        val m = Monochrome.convert(a.bitmap)
                        Artwork(m.bitmap, a.isBanner, m.darkTile)
                    }).also { source.disk?.save(key, app.packageName, it) }
                }
            }?.also { source.cache.put(key, it) }
    }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val art = artwork
    val tileBg = when {
        !mono -> Color(0x33FFFFFF)
        art?.darkTile == true -> Color(0xFF17181B)
        else -> Color.White
    }

    Card(
        onClick = onClick,
        onLongClick = onMenu,
        modifier = modifier
            .aspectRatio(16f / 9f)
            .onFocusChanged { focused = it.isFocused }
            .okKeys(onClick, onMenu),
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
        scale = CardDefaults.scale(focusedScale = if (look.waterdropApps) 1.13f else 1.1f),
        border = CardDefaults.border(
            focusedBorder = Border.None, // kein Fokusrahmen an App-Kacheln (nur Leuchten und Vergrößerung)
        ),
        // Sehr helles Blau, ca. 30 % kräftiger als zuvor
        glow = CardDefaults.glow(focusedGlow = androidx.tv.material3.Glow(Glass.Glow.copy(alpha = 0.85f), 18.dp)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (mono) 0.8f else 1f }   // Monochrom: 80 % Deckkraft
                .background(tileBg)
                .waterdrop(look.waterdropApps && focused, shape, strength = 1.54f),
            contentAlignment = Alignment.Center,
        ) {
            when {
                // Plex Player und Play Me: eigenes Banner mit Symbol, Verlauf wie HBO Max (Plex Player ist keine eigene App)
                // Monochrom: weiße Kachel, Umriss schwarz (wie die anderen Apps); sonst Verlauf-Banner, Umriss weiß – ohne Schriftzug
                isBuiltinPlayer(app.packageName) -> Box(Modifier.fillMaxSize()
                    .then(if (mono) Modifier else Modifier.playerTileBackground()),
                    contentAlignment = Alignment.Center) {
                    MediaIcon(playerGlyph(app.packageName), if (mono) Color(0xFF111111) else Color.White, Modifier.fillMaxHeight(0.7f).aspectRatio(1f))
                }
                art != null && art.isBanner -> Image(
                    bitmap = art.image,
                    contentDescription = app.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxSize().padding(6.dp),
                ) {
                    if (art != null) {
                        Image(bitmap = art.image, contentDescription = null, modifier = Modifier.fillMaxHeight(0.55f).aspectRatio(1f))
                    }
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (mono && art?.darkTile != true) Color(0xFF111111) else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** App-Icon für Listenzeilen (immer das quadratische Icon, nicht das Banner). */
@Composable
fun AppIcon(app: AppEntry, modifier: Modifier = Modifier) {
    val enabled = LocalArtworkEnabled.current
    val source = LocalArtworkSource.current
    val key = "icon:" + app.packageName
    val icon by produceState(if (enabled) source.cache.get(key) else null, key, enabled) {
        value = if (!enabled) null else source.cache.get(key)
            ?: withContext(Dispatchers.IO) { source.repo.loadIcon(app) }?.also { source.cache.put(key, it) }
    }
    val art = icon
    if (art != null) {
        Image(
            bitmap = art.image,
            contentDescription = null,
            modifier = modifier.size(Glass.IconBox).clip(RoundedCornerShape(7.dp)),
        )
    } else {
        Box(modifier.size(Glass.IconBox).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            if (isBuiltinPlayer(app.packageName)) MediaIcon(playerGlyph(app.packageName), Color.White, Modifier.size(Glass.IconSize))
        }
    }
}
