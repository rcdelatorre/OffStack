package com.example.core.common

/**
 * Explicit result wrapper used across repositories and hardware sources so
 * failures stay strongly typed instead of propagating untracked exceptions.
 */
sealed interface AppResult<out T> {

    /** Successful outcome carrying a validated domain payload. */
    data class Success<T>(val data: T) : AppResult<T>

    /** Failure outcome with a human-readable message and optional cause. */
    data class Error(
        val message: String,
        val cause: Throwable? = null,
    ) : AppResult<Nothing>
}

/**
 * Convenience helper to transform a [Success] payload while preserving errors.
 */
inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> {
    return when (this) {
        is AppResult.Success -> AppResult.Success(transform(data))
        is AppResult.Error -> this
    }
}
