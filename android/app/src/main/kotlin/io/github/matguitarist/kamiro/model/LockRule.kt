package io.github.matguitarist.kamiro.model

/** When Kamiro asks who's there: at its start, and after more than a minute out of sight. */
class LockRule(isOn: Boolean, private val now: () -> Long) {
    var isLocked = isOn
        private set
    private var left: Long? = null

    fun leave() { left = now() }

    fun comeBack(isOn: Boolean) {
        if (!isOn) isLocked = false
        else if (left?.let { now() - it >= AWAY } == true) isLocked = true
        left = null
    }

    fun unlock() { isLocked = false }

    companion object {
        /** Milliseconds: long enough to look at a file in another app and come back. */
        const val AWAY = 60_000L
    }
}
