package dev.valid7996.narcicgeteway.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object SharedExecutors {
    private fun boundedDaemonPool(prefix: String, maxThreads: Int): ThreadPoolExecutor {
        val nextId = AtomicInteger(1)
        val factory = ThreadFactory { runnable ->
            Thread(runnable, "$prefix-${nextId.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
        return ThreadPoolExecutor(
            maxThreads,
            maxThreads,
            15L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(),
            factory,
        ).apply {
            allowCoreThreadTimeOut(true)
        }
    }

    val dnsLookupPool: ThreadPoolExecutor by lazy { boundedDaemonPool("nrg-dns-lookup", 4) }

    val bridgeResolverPool: ThreadPoolExecutor by lazy { boundedDaemonPool("nrg-bridge-dns", 4) }

    val ioCleanupPool: ThreadPoolExecutor by lazy { boundedDaemonPool("nrg-io-cleanup", 2) }

    val ioCleanupDispatcher: CoroutineDispatcher by lazy { ioCleanupPool.asCoroutineDispatcher() }
}
