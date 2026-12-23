package dev.valid7996.narcicgeteway.platform

import dev.valid7996.narcicgeteway.core.SharedExecutors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.Closeable
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicBoolean

fun HttpURLConnection.disconnectQuietly() {
    try {
        disconnect()
    } catch (t: RuntimeException) {
        if (t.javaClass.name == "android.os.NetworkOnMainThreadException") {
            runCatching { SharedExecutors.ioCleanupPool.execute { runCatching { disconnect() } } }
        }
    }
}

/**
 * Triggers [HttpURLConnection.disconnect] asynchronously so coroutine cancellation callbacks
 * never block on OpenJDK's synchronized `HttpURLConnection.disconnect()` monitor during stalled I/O.
 */
fun HttpURLConnection.disconnectAsync() {
    runCatching {
        SharedExecutors.ioCleanupPool.execute { runCatching { disconnect() } }
    }.onFailure { disconnectQuietly() }
}

fun Closeable?.closeQuietly() {
    if (this == null) return
    try {
        close()
    } catch (t: RuntimeException) {
        if (t.javaClass.name == "android.os.NetworkOnMainThreadException") {
            runCatching { SharedExecutors.ioCleanupPool.execute { runCatching { close() } } }
        }
    } catch (_: Throwable) {
    }
}

fun platformHttpFailure(cause: NullPointerException): IOException = IOException("connection failed", cause)

/**
 * Runs [block] with an armed cancellation watcher on [SharedExecutors.ioCleanupDispatcher] so
 * blocking sockets or HTTP connections are closed immediately on coroutine cancellation instead of
 * waiting for `invokeOnCompletion` after a read/connect timeout expires.
 */
internal suspend inline fun <T> withImmediateCancel(
    crossinline onCancel: () -> Unit,
    crossinline block: suspend () -> T,
): T = coroutineScope {
    val armed = AtomicBoolean(true)
    val watcher = launch(SharedExecutors.ioCleanupDispatcher, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } catch (e: CancellationException) {
            if (armed.get()) runCatching { onCancel() }
            throw e
        }
    }
    try {
        block()
    } finally {
        armed.set(false)
        watcher.cancel()
    }
}
