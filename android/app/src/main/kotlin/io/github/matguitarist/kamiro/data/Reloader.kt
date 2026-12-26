package io.github.matguitarist.kamiro.data

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/**
 * Reads again when something changed, without ever cutting a reading short: a burst of changes gives one reading,
 * and one more if something changed meanwhile. After a reading it rests as long as the reading took, so a folder that
 * never stops changing doesn't keep the phone busy.
 */
class Reloader(
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val read: suspend () -> Unit,
) {
    private val changes = Channel<Unit>(Channel.CONFLATED)

    fun changed() {
        changes.trySend(Unit)
    }

    /** Works until cancelled. */
    suspend fun run() {
        for (change in changes) {
            val start = now()
            read()
            delay((now() - start).coerceIn(MIN_REST, MAX_REST))
        }
    }

    companion object {
        const val MIN_REST = 100L
        const val MAX_REST = 5_000L
    }
}
