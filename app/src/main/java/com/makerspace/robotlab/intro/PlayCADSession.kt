package com.makerspace.robotlab.intro

/** Snapshot of an in-flight intro so a recreated spatial window (Home -> resume) continues, not restarts. */
data class IntroResumeSnapshot(
    val elapsed: Float,
    val state: IntroState,
    val easterMode: Int,
    val easterElapsed: Float,
    val nextEasterMode: Int,
    val bootPlayed: Boolean,
    val confirmPlayed: Boolean,
    val chimePlayed: Boolean,
)

/** Process-level session holder (same PID across PICO spatial window recreation). */
object PlayCADSession {
    var processInitialized: Boolean = false
    var workspaceReached: Boolean = false
    var introSnapshot: IntroResumeSnapshot? = null
}
