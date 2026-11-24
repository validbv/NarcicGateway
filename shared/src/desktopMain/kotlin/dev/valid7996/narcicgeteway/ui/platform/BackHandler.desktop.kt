package dev.valid7996.narcicgeteway.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import java.util.concurrent.CopyOnWriteArrayList

object DesktopBackDispatcher {
    private data class Entry(val id: Long, val handler: () -> Boolean)
    private val entries = CopyOnWriteArrayList<Entry>()
    private var nextId = 0L

    internal fun register(handler: () -> Boolean): Long {
        val id = synchronized(this) { ++nextId }
        entries.add(Entry(id, handler))
        return id
    }

    internal fun unregister(id: Long) {
        entries.removeIf { it.id == id }
    }

    fun dispatchBack(): Boolean {
        for (i in entries.size - 1 downTo 0) {
            val entry = entries.getOrNull(i) ?: continue
            if (entry.handler()) return true
        }
        return false
    }
}

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnBack by rememberUpdatedState(onBack)

    DisposableEffect(Unit) {
        val id = DesktopBackDispatcher.register {
            if (currentEnabled) {
                currentOnBack()
                true
            } else {
                false
            }
        }
        onDispose { DesktopBackDispatcher.unregister(id) }
    }
}
