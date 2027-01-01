package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.core.AppLog as Log
import java.io.File

/**
 * Separated Xray is a child process; its stderr is captured by [XrayProcess]
 * into LogBus and the runtime report. This only surfaces a crash file left
 * by the old combined core so an upgrade does not hide the last failure.
 */
internal object CoreCrashLog {
    private const val TAG = "CoreCrash"
    private const val FILE = "core-crash.txt"
    private const val LAST = "core-crash-last.txt"
    private const val SHOWN = 8 * 1024

    fun install(context: Context) {
        val dir = context.filesDir
        val previous = File(dir, "$FILE.prev")
        if (!previous.isFile || previous.length() == 0L) return
        val text = runCatching { previous.readText() }.getOrNull().orEmpty()
        runCatching {
            previous.copyTo(File(dir, LAST), overwrite = true)
            previous.delete()
        }
        if (text.isNotBlank()) Log.e(TAG, "the core failed during the last run:\n" + text.take(SHOWN))
    }
}
