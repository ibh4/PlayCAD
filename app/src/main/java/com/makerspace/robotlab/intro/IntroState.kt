package com.makerspace.robotlab.intro

/** State machine for the spatial cinematic opening. */
enum class IntroState {
    LOADING,
    REVEAL,
    APPROACH,
    DECELERATE,
    GREETING,
    BRAND_REVEAL,
    READY,
    ENTER_WORKSPACE,
}

/**
 * Camera-relative spatial anchor notes for the intro (content space of the SpatialView).
 * The volumetric window clips content behind the 2D panel plane (z ~= -0.64m in the emulator),
 * so the approach distance is compressed to the visible stage while the robot keeps a constant
 * scale and true perspective translation. Codex can tune IntroConfig START_Z / STOP_Z.
 */
object IntroCameraReference {
    const val STAGE_Z_BACK_LIMIT = -0.64f
    const val STAGE_Z_FRONT_LIMIT = 0.64f
}
