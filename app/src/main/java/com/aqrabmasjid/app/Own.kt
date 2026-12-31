package com.aqrabmasjid.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/**
 * «أضف صوتًا من جوالك» (29 Dec 2026): the user's own adhan or alert sound, for each alert of each prayer.
 * The file is copied inside the app and stays on this phone; nothing is uploaded.
 * [AdhanService] plays it (with a stop button), so the system needs no permission to read it.
 */
object Own {
    const val REQ = 57
    private const val MAX = 40L * 1024 * 1024
    private const val SHORT = 30   // seconds; longer = a full adhan

    private fun sp(c: Context) = c.getSharedPreferences("aqrab", Context.MODE_PRIVATE)
    // Not in the phone backup: a big adhan could push the settings out of it
    private fun dir(c: Context) = File(c.noBackupFilesDir, "own").apply { mkdirs() }
    private fun key(s: Prefs.Sec, p: Prayer) = "own_${s}_${p}"

    fun file(c: Context, id: String) = File(dir(c), id)
    fun name(c: Context, id: String): String = sp(c).getString("ownname_$id", null) ?: Alerts.Tone.CUSTOM.label

    /** Saved sounds, oldest first. */
    fun all(c: Context): List<String> = dir(c).listFiles()?.filter { !it.name.endsWith(".tmp") }?.map { it.name }?.sorted().orEmpty()

    /** The own sound of this alert; null = none, or the file is gone (then the beeps ring). */
    fun id(c: Context, s: Prefs.Sec, p: Prayer): String? = sp(c).getString(key(s, p), null)?.takeIf { file(c, it).length() > 0 }

    fun set(c: Context, s: Prefs.Sec, p: Prayer, id: String?) =
        sp(c).edit().apply { if (id == null) remove(key(s, p)) else putString(key(s, p), id) }.apply()

    /**
     * Give the same sound to another prayer. A full adhan is not copied to Fajr («الصلاة خير من النوم»):
     * Fajr rings the beeps until the user picks a sound for Fajr itself.
     */
    fun share(c: Context, s: Prefs.Sec, p: Prayer, id: String?) = set(c, s, p, id?.takeIf { !skipsFajr(c, s, it) || p != Prayer.FAJR })
    fun skipsFajr(c: Context, s: Prefs.Sec, id: String) = s == Prefs.Sec.ADHAN && sp(c).getInt("ownsec_$id", 0) > SHORT

    /** Open the phone's files; the answer comes to the activity's onActivityResult with [REQ]. */
    fun pick(a: Activity, s: Prefs.Sec, p: Prayer?): Boolean {
        sp(a).edit().putString("own_wait", "$s|${p ?: ""}").apply()   // kept if Android closes the app meanwhile
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "application/ogg"))
        return try { @Suppress("DEPRECATION") a.startActivityForResult(i, REQ); true } catch (_: Exception) { false }
    }

    /** Which alert the picked file is for. */
    fun waiting(c: Context): Pair<Prefs.Sec, Prayer?>? {
        val w = sp(c).getString("own_wait", null)?.split("|") ?: return null
        val s = runCatching { Prefs.Sec.valueOf(w[0]) }.getOrNull() ?: return null
        return s to runCatching { Prayer.valueOf(w[1]) }.getOrNull()
    }

    /** Copy the picked file and check that it plays (runs off the main thread). Null = can not be used. */
    fun save(c: Context, src: Uri): String? {
        val id = System.currentTimeMillis().toString()
        val tmp = File(dir(c), "$id.tmp")
        try {
            var n = ""
            c.contentResolver.query(src, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) n = it.getString(0).orEmpty() }
            c.contentResolver.openInputStream(src)!!.use { inp -> tmp.outputStream().use { out ->
                val b = ByteArray(64 * 1024); var sum = 0L
                while (true) { val r = inp.read(b); if (r < 0) break; sum += r; if (sum > MAX) throw Exception("too big"); out.write(b, 0, r) }
            } }
            val mp = MediaPlayer()
            val ms = try { mp.setDataSource(tmp.absolutePath); mp.prepare(); mp.duration } finally { mp.release() }
            if (ms < 200) throw Exception("empty")
            clean(c)
            if (!tmp.renameTo(file(c, id))) throw Exception("rename")
            sp(c).edit().putString("ownname_$id", n.substringBeforeLast('.').replace('_', ' ').trim().take(40).ifEmpty { Alerts.Tone.CUSTOM.ar })
                .putInt("ownsec_$id", (ms + 999) / 1000).apply()
            return id
        } catch (_: Exception) { tmp.delete(); return null }
    }

    /** Delete the sounds no alert uses. */
    private fun clean(c: Context) {
        val used = Prefs.Sec.values().flatMap { s -> Prayer.values().mapNotNull { id(c, s, it) } }.toSet()
        for (id in all(c)) if (id !in used) { file(c, id).delete(); sp(c).edit().remove("ownname_$id").remove("ownsec_$id").apply() }
    }

    /** Ring the own sound now. False = could not (phone on silent, in a call, no file): the normal alert rings. */
    fun start(c: Context, s: Prefs.Sec, p: Prayer, title: String): Boolean = id(c, s, p)?.let { Adhan.play(c, file(c, it), title, true) } ?: false
}
