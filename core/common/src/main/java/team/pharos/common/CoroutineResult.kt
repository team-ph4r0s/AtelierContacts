package team.pharos.common

import kotlin.coroutines.cancellation.CancellationException

/**
 * Executes [block] and encapsulates its return value as a [Result.success], or catches any
 * non-cancellation [Throwable] as a [Result.failure].
 *
 * [CancellationException] is always rethrown to preserve structured coroutine cancellation.
 */
inline fun <R> runCatchingCancellable(block: () -> R): Result<R> {
    return try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }
}

/**
 * Executes [block] with `this` as its receiver and encapsulates its return value as a
 * [Result.success], or catches any non-cancellation [Throwable] as a [Result.failure].
 *
 * [CancellationException] is always rethrown to preserve structured coroutine cancellation.
 */
inline fun <T, R> T.runCatchingCancellable(block: T.() -> R): Result<R> {
    return try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }
}
