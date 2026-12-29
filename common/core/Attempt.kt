package app.materialbox.common

import kotlin.coroutines.cancellation.CancellationException

/**
 * runCatching for coroutines: being cancelled isn't a failure. With plain runCatching, a search that
 * was replaced by a newer one would carry on and show its "failure" over the new results.
 */
inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
