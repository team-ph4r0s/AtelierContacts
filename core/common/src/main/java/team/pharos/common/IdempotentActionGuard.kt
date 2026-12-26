package team.pharos.common

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Prevents concurrent or re-entrant execution of an action.
 *
 * The active flag is released strictly in a `finally` block and exceptions (including
 * coroutine cancellation) are never swallowed.
 */
class IdempotentActionGuard {
    private val running = AtomicBoolean(false)

    /** Whether an action is currently executing under this guard. */
    val isRunning: Boolean
        get() = running.get()

    /**
     * Runs [block] if no action is currently active, returning its result; otherwise skips
     * execution and returns `null`.
     */
    inline fun <T> runOrSkip(block: () -> T): T? {
        if (!acquire()) return null
        return try {
            block()
        } finally {
            release()
        }
    }

    @PublishedApi
    internal fun acquire(): Boolean = running.compareAndSet(false, true)

    @PublishedApi
    internal fun release() {
        running.set(false)
    }
}

/**
 * Prevents concurrent or re-entrant execution of actions sharing the same key [K].
 *
 * Distinct keys may execute concurrently. Each key is released strictly in a `finally` block
 * and exceptions (including coroutine cancellation) are never swallowed.
 */
class KeyedActionGuard<K : Any> {
    private val activeKeys: MutableSet<K> = ConcurrentHashMap.newKeySet()

    /** Whether an action for [key] is currently executing under this guard. */
    fun isRunning(key: K): Boolean = key in activeKeys

    /**
     * Runs [block] if no action is currently active for [key], returning its result; otherwise
     * skips execution and returns `null`.
     */
    inline fun <T> runOrSkip(key: K, block: () -> T): T? {
        if (!acquire(key)) return null
        return try {
            block()
        } finally {
            release(key)
        }
    }

    @PublishedApi
    internal fun acquire(key: K): Boolean = activeKeys.add(key)

    @PublishedApi
    internal fun release(key: K) {
        activeKeys.remove(key)
    }
}
