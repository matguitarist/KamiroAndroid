package io.github.matguitarist.kamiro.ui

/** A page to open on, for screenshots: which one, the folder it shows, and the [other] side's. */
data class Snapshot(val page: String, val path: String?, val other: String? = null)
