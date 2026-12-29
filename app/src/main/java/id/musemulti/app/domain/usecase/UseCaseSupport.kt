package id.musemulti.app.domain.usecase

import androidx.room.withTransaction
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.RollbackException
import id.musemulti.app.data.db.AppDatabase
import kotlinx.coroutines.CancellationException

/** Runs [block] in a Room transaction; [RollbackException] becomes a failure without leaking. */
suspend fun <T> runTx(db: AppDatabase, block: suspend () -> T): AppResult<T> = try {
    AppResult.Success(db.withTransaction { block() })
} catch (e: RollbackException) {
    AppResult.Failure(e.error)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    AppResult.Failure(AppError.Unexpected(e.javaClass.simpleName))
}

/** Unwraps an [AppResult] inside a transaction, rolling back on failure. */
fun <T> AppResult<T>.orRollback(): T = when (this) {
    is AppResult.Success -> value
    is AppResult.Failure -> throw RollbackException(error)
}

suspend fun takenNames(db: AppDatabase): Set<String> {
    val out = mutableSetOf<String>()
    db.accountDao().getAll().forEach { out += id.musemulti.app.core.AccountValidator.nameKey(it.name) }
    db.groupDao().getAll().forEach { out += it.nameKey }
    return out
}
