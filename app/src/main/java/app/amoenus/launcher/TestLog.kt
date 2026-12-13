// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.util.Log

/**
 * Protokoll der Wiedergabe (logcat-Tag „AmoenusTest“). Fehler werden immer geschrieben.
 * Die ausführlichen Testmeldungen sind in der finalen Version aus ([VERBOSE] = false): Der Text wird dann
 * gar nicht erst zusammengesetzt, und R8 entfernt die Aufrufe beim Bauen. Für eine Testversion auf true setzen.
 */
object TestLog {
    const val TAG = "AmoenusTest"
    const val VERBOSE = false
    inline fun i(msg: () -> String) { if (VERBOSE) Log.i(TAG, msg()) }
    fun e(msg: String, t: Throwable? = null) { Log.e(TAG, msg, t) }
}
