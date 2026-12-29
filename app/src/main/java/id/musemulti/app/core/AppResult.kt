package id.musemulti.app.core

/** Result type used across backend/use cases. */
sealed interface AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>
}

inline fun <T> AppResult<T>.onSuccess(block: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Success) block(value)
    return this
}

inline fun <T> AppResult<T>.onFailure(block: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Failure) block(error)
    return this
}

fun <T> AppResult<T>.getOrNull(): T? = (this as? AppResult.Success)?.value

fun AppResult<*>.errorOrNull(): AppError? = (this as? AppResult.Failure)?.error

fun fail(error: AppError): AppResult<Nothing> = AppResult.Failure(error)

fun fail(code: ValidationCode): AppResult<Nothing> = AppResult.Failure(AppError.Validation(code))

fun fail(reason: ConflictReason): AppResult<Nothing> = AppResult.Failure(AppError.Conflict(reason))

enum class ValidationCode {
    EMPTY,
    TOO_LONG,
    TAKEN,
    INVALID,
    NO_MEMBERS,
    EMPTY_SELECTION,
}

enum class ConflictReason {
    ALREADY_IN_GROUP,
    MEMBER_IN_GROUP,
    NAME_TAKEN,
    ALREADY_ACTIVE,
    IN_FLIGHT,
}

enum class UpdateStage { CHECK, DOWNLOAD, VERIFY, PERMISSION, INSTALL }

enum class UpdateErrorCode {
    NETWORK,
    HTTP,
    TOO_LARGE,
    REDIRECT,
    URL_NOT_ALLOWED,
    SIGNATURE,
    VALIDATION,
    HASH_MISMATCH,
    SIZE_MISMATCH,
    STORAGE_FULL,
    IO,
    NO_ACTIVITY,
    CANCELLED,
}

sealed interface AppError {
    data class Validation(val code: ValidationCode) : AppError
    data object NotFound : AppError
    data class Conflict(val reason: ConflictReason) : AppError
    data object EngineUnsupported : AppError
    data object SessionUnavailable : AppError
    data object Unsupported : AppError
    data object CannotDismissMandatory : AppError

    /** Rejected update payload / manifest / network (see [UpdateErrorCode]). */
    data class UpdateRejected(
        val code: UpdateErrorCode,
        val retryable: Boolean = false,
        val detail: String? = null,
    ) : AppError

    data class Unexpected(val detail: String? = null) : AppError
}

/** Thrown inside a transaction to roll back and map to [AppError]. */
class RollbackException(val error: AppError) : RuntimeException(error.toString())
