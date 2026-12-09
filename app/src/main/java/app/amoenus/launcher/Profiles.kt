// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Ein Benutzerprofil. Profil 1 nutzt die bisherigen Einstellungsdateien (Übernahme der alten Einstellungen). */
data class Profile(
    val id: Int,
    val firstName: String,
    val lastName: String,
    val color: Long,
    val photo: String?,
    val pinHash: String?,
) {
    val initials: String
        get() = (firstName.trim().take(1) + lastName.trim().take(1)).uppercase().ifEmpty { "?" }
    val fullName: String get() = listOf(firstName.trim(), lastName.trim()).filter { it.isNotEmpty() }.joinToString(" ")
    val hasPin: Boolean get() = pinHash != null

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("first", firstName); put("last", lastName); put("color", color)
        put("photo", photo); put("pin", pinHash)
    }

    companion object {
        fun fromJson(o: JSONObject) = Profile(
            id = o.getInt("id"),
            firstName = o.optString("first"),
            lastName = o.optString("last"),
            color = o.optLong("color", ProfileColors.first()),
            photo = o.optString("photo").takeIf { o.has("photo") && !o.isNull("photo") && it.isNotEmpty() },
            pinHash = o.optString("pin").takeIf { o.has("pin") && !o.isNull("pin") && it.isNotEmpty() },
        )
    }
}

/** Farben für Profilkreise ohne Foto (Anfangsbuchstaben). */
val ProfileColors = listOf(0xFF1D9E75, 0xFFD85A30, 0xFF534AB7, 0xFFBA7517, 0xFF185FA5, 0xFFD4537E, 0xFF639922, 0xFF5F5E5A)

/**
 * Benutzerprofile (optional, Schalter unter Einstellungen › Benutzer).
 *
 * Jedes Profil hat eigene Einstellungsdateien: Launcher („launcher“), Plex („plex_engine“, Zwischenspeicher)
 * und Wetter („weather“). Profil 1 nutzt die Dateien ohne Zusatz, damit die bisherigen Einstellungen erhalten bleiben;
 * weitere Profile bekommen „_p<ID>“. Beim Wechsel wird die Activity neu aufgebaut und lädt die Dateien des Profils.
 */
object Profiles {
    private lateinit var sp: SharedPreferences
    private lateinit var avatarDir: File

    var list by mutableStateOf<List<Profile>>(emptyList()); private set
    var enabled by mutableStateOf(false); private set
    var pickOnStart by mutableStateOf(false); private set
    var activeId by mutableStateOf(1); private set
    var welcomeDone by mutableStateOf(true); private set

    fun finishWelcome() { welcomeDone = true; sp.edit().putBoolean("welcome_done", true).apply() }

    /** Nach einer Auswahl auf der Anmeldeseite: beim Neuaufbau nicht gleich wieder die Anmeldeseite zeigen. */
    var justPicked = false

    /** Nach „Abmelden“: Anmeldeseite zeigen, bis jemand ausgewählt wurde (übersteht den Neuaufbau der Activity). */
    var loggedOut = false

    fun init(context: Context) {
        sp = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
        avatarDir = File(context.filesDir, "avatars").apply { mkdirs() }
        list = runCatching {
            val a = JSONArray(sp.getString("list", "[]"))
            List(a.length()) { Profile.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        enabled = sp.getBoolean("enabled", false) && list.isNotEmpty()
        pickOnStart = sp.getBoolean("pick_on_start", false)
        // Willkommensseite nur nach einer Neuinstallation: Wer den Launcher schon genutzt hat, sieht sie nicht
        welcomeDone = sp.getBoolean("welcome_done", false) ||
            context.getSharedPreferences("launcher", Context.MODE_PRIVATE).contains("favorites")
        activeId = sp.getInt("active", 1).takeIf { id -> list.any { it.id == id } } ?: list.firstOrNull()?.id ?: 1
    }

    /** Zusatz für die Einstellungsdateien des aktiven Profils („“ für Profil 1). */
    val suffix: String get() = suffixFor(if (enabled) activeId else 1)
    private fun suffixFor(id: Int) = if (id == 1) "" else "_p$id"

    val active: Profile? get() = if (enabled) list.firstOrNull { it.id == activeId } else null

    private fun save() {
        sp.edit()
            .putString("list", JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())
            .putBoolean("enabled", enabled)
            .putBoolean("pick_on_start", pickOnStart)
            .putInt("active", activeId)
            .apply()
    }

    fun switchEnabled(on: Boolean) { enabled = on && list.isNotEmpty(); save() }
    fun switchPickOnStart(on: Boolean) { pickOnStart = on; save() }

    /** Legt ein Profil an. Das erste Profil bekommt ID 1 (= bisherige Einstellungen). */
    fun create(firstName: String, lastName: String, color: Long, photo: String?, pin: String?): Profile {
        val id = if (list.isEmpty()) 1 else (list.maxOf { it.id } + 1)
        val p = Profile(id, firstName.trim(), lastName.trim(), color, photo, pin?.let(::hash))
        list = list + p
        if (list.size == 1) activeId = id
        save()
        return p
    }

    fun update(p: Profile) { list = list.map { if (it.id == p.id) p else it }; save() }

    fun setPin(id: Int, pin: String?) { list.firstOrNull { it.id == id }?.let { update(it.copy(pinHash = pin?.let(::hash))) } }

    fun checkPin(p: Profile, pin: String) = p.pinHash == null || p.pinHash == hash(pin)

    /** Profil löschen (nicht das aktive): Einstellungen, Plex-Zwischenspeicher und Profilbild werden entfernt. */
    fun delete(context: Context, id: Int) {
        if (id == activeId) return
        list = list.filterNot { it.id == id }
        save()
        val s = suffixFor(id)
        if (s.isNotEmpty()) {
            listOf("launcher", "plex_engine", "weather").forEach { name ->
                context.getSharedPreferences(name + s, Context.MODE_PRIVATE).edit().clear().commit()
                File(context.filesDir.parentFile, "shared_prefs/$name$s.xml").delete()
            }
            File(context.filesDir, "plex_cache$s").deleteRecursively()
        }
        File(avatarDir, "$id.jpg").delete()
    }

    fun setActive(id: Int) { if (list.any { it.id == id }) { activeId = id; save() } }

    /** Geladene Profilbilder (je 256 px), damit nicht jeder Profilkreis das Bild neu lädt. */
    private val avatars = LruCache<String, Bitmap>(8)
    fun avatarBitmap(path: String): Bitmap? = avatars.get(path) ?: runCatching { BitmapFactory.decodeFile(path) }.getOrNull()?.also { avatars.put(path, it) }
    fun clearAvatarCache() = avatars.evictAll()

    /** Foto quadratisch zuschneiden, auf 256 px verkleinern und als Profilbild speichern. */
    fun saveAvatar(id: Int, source: File): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 256 && bounds.outHeight / (sample * 2) >= 256) sample *= 2
        val bmp = BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val side = minOf(bmp.width, bmp.height)
        val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, 256, 256, true)
        val out = File(avatarDir, "$id.jpg")
        out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        avatars.remove(out.path)
        out.path
    }.getOrNull()

    /** Vorläufiges Profilbild während des Anlegens (ID noch unbekannt). */
    fun saveDraftAvatar(source: File): String? = saveAvatar(0, source)?.let { path ->
        val f = File(avatarDir, "draft-${System.currentTimeMillis()}.jpg")
        File(path).renameTo(f); f.path
    }

    fun adoptDraft(id: Int, draft: String?): String? {
        if (draft == null) return null
        val f = File(draft); if (!f.exists()) return null
        val target = File(avatarDir, "$id.jpg")
        target.delete(); f.renameTo(target)
        avatars.remove(target.path); avatars.remove(draft)
        return target.path
    }

    private fun hash(pin: String): String =
        MessageDigest.getInstance("SHA-256").digest(("amoenus:" + pin).toByteArray()).joinToString("") { "%02x".format(it) }
}
