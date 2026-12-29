package io.github.mgabor11.airportsmcp.api

import kotlin.time.Duration

/** Every way a request can end. The compiler makes the caller handle each one, which an exception would not. */
internal sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>

    /** A failure carries no value, so the same one fits a request for anything. */
    sealed interface Failure : ApiResult<Nothing>

    data object NotFound : Failure

    data object TimedOut : Failure

    /** Too many requests, by the API's count or by ours. [retryAfter] is null if nobody knows how long to wait. */
    data class RateLimited(val retryAfter: Duration?) : Failure

    /** The API ignored the cursor and started again from the first page. Only a list can end this way. */
    data object InvalidCursor : Failure

    /** The API couldn't be reached, reported an error, or sent something other than what was asked for. */
    data object Unavailable : Failure
}
