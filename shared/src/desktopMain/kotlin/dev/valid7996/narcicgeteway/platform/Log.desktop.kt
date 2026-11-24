package dev.valid7996.narcicgeteway.platform

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DesktopLogSink {
    @Volatile
    var fileWriter: ((String) -> Unit)? = null
}

private val logTimeFormat = ThreadLocal.withInitial { SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US) }

actual fun platformLog(tag: String, message: String) {
    val pid = runCatching { ProcessHandle.current().pid().toInt() }.getOrDefault(0)
    InAppLog.write('I', tag, message, null, pid)
    val ts = logTimeFormat.get()!!.format(Date())
    val line = "$ts I/$tag: $message"
    DesktopLogSink.fileWriter?.let { write ->
        runCatching { write(line) }
    }
}
