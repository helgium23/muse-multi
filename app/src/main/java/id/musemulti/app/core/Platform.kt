package id.musemulti.app.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.util.UUID

/** Wall clock abstraction; domain code never calls System.currentTimeMillis directly. */
fun interface Clock {
    fun now(): Long
}

class SystemClock : Clock {
    override fun now(): Long = System.currentTimeMillis()
}

fun interface IdGenerator {
    fun newId(): String
}

class UuidGenerator : IdGenerator {
    override fun newId(): String = UUID.randomUUID().toString()
}

data class DispatcherProvider(
    val io: CoroutineDispatcher = Dispatchers.IO,
    val main: CoroutineDispatcher = Dispatchers.Main,
    val default: CoroutineDispatcher = Dispatchers.Default,
)

interface NetworkMonitor {
    val online: Boolean
}

/** Simple in-memory safe log; never receives cookies, URLs with query tokens or credentials. */
class SafeLog(private val sink: (String, String) -> Unit = { _, _ -> }) {
    fun i(tag: String, message: String) = sink("I/$tag", message)
    fun w(tag: String, message: String) = sink("W/$tag", message)
    fun e(tag: String, message: String) = sink("E/$tag", message)
}
