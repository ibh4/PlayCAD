package com.makerspace.robotlab.intro

/**
 * All spatial distances, timeline beats and motion amplitudes for the PlayCAD intro.
 * Tune here — no magic numbers are spread across the intro modules.
 */
object IntroConfig {
    // ---------------------------------------------------------------- timeline (seconds)
    const val T_START = 0.0f
    const val T_REVEAL_END = 0.8f
    const val T_APPROACH_START = 0.8f
    const val T_APPROACH_ACCEL_END = 1.2f
    const val T_DECEL_START = 3.5f
    const val T_STOP = 4.5f
    const val T_LOOK_UP_END = 4.8f
    const val T_GREET_END = 5.2f // 0.4s calm pause after look-up before brand appears
    const val T_TITLE_START = 5.2f
    const val T_SUBTITLE_START = 5.86f
    const val T_SLOGAN_START = 6.30f
    const val T_BUTTON_START = 6.74f
    const val T_READY = 7.5f

    // reveal durations (sequential, all settle before T_READY)
    const val REVEAL_FADE_DURATION = 0.65f
    const val TITLE_DURATION = 0.65f
    const val SUBTITLE_DURATION = 0.44f
    const val SLOGAN_DURATION = 0.44f
    const val BUTTON_DURATION = 0.50f

    // ---------------------------------------------------------------- spatial reference (SpatialView content space)
    // Camera sits near z = +0.69 looking toward -Z. Robot starts ~4.9m ahead and stops ~1.9m ahead.
    // NOTE: SpatialView clips 3D content to the volumetric window box (z_back ~= -0.64m in emulator),
    // so distances are compressed to the visible stage while keeping a constant robot scale.
    // Uniform 1.5x space zoom (paired with defaultsize=1920dp & UI_SCALE=2.78) brings the
    // transparent intro closer to the user while keeping the same composition.
    var GROUND_Y = -0.48f
    var START_Z = -0.63f
    var STOP_Z = 0.03f
    const val ROBOT_YAW_FACING_USER = -90f // glTF +X forward rotated to content +Z (toward viewer)
    var ROBOT_SCALE = 1.02f // constant scene scale; approach uses true translation, never animated scale
    val APPROACH_DISTANCE get() = STOP_Z - START_Z

    // ---------------------------------------------------------------- quadruped trot
    var STRIDE_LENGTH = 0.15f // metres per full diagonal cycle (matched to compressed stage travel)
    const val TROT_DUTY = 0.5f
    var TROT_LIFT = 0.075f
    var BODY_BOB_AMPLITUDE = 0.0135f
    var BODY_PITCH_AMPLITUDE = 0.022f // rad (~1.25°)
    const val HIP_X_FRONT = 0.1934f
    const val HIP_X_REAR = -0.1934f

    // ---------------------------------------------------------------- stop / greeting / idle
    const val STOP_DIP_PITCH = -0.030f // rad, small forward cushion
    const val GREET_PITCH = 0.060f // rad, nose-up "looking at you"
    const val GREET_LIFT = 0.033f
    const val GREET_FRONT_FOOT_X = -0.018f
    const val GREET_REAR_FOOT_X = 0.012f
    const val IDLE_ALERT_PITCH = 0.026f
    const val IDLE_ALERT_LIFT = 0.015f
    const val IDLE_BREATH_AMPLITUDE = 0.0045f
    const val IDLE_BREATH_PERIOD = 3.6f
    const val IDLE_PITCH_BREATH = 0.007f
    const val IDLE_WEIGHT_SHIFT_Z = 0.015f
    const val IDLE_WEIGHT_PERIOD = 8.5f
    const val IDLE_YAW_SWAY_DEG = 2.2f
    const val EASTER_DURATION = 1.6f
    const val EASTER_BOW_PITCH = 0.075f
    const val EASTER_BOW_LIFT = 0.030f
    const val EASTER_HAPPY_BOUNCE = 0.033f

    // ---------------------------------------------------------------- transition to workspace
    const val TRANSITION_DURATION = 1.3f
    const val TRANSITION_TITLE_FADE = 0.35f
    const val TRANSITION_LIBRARY_START = 0.22f
    const val TRANSITION_LIBRARY_DURATION = 0.42f
    const val TRANSITION_RIGHT_START = 0.34f
    const val TRANSITION_RIGHT_DURATION = 0.42f
    const val TRANSITION_BOTTOM_START = 0.46f
    const val TRANSITION_BOTTOM_DURATION = 0.42f
    const val TRANSITION_HEADER_START = 0.28f
    const val TRANSITION_HEADER_DURATION = 0.38f
    const val TRANSITION_INTRO_FADE = 0.45f

    // ---------------------------------------------------------------- UI layout (dp / sp in scaled density)
    const val BRAND_COLUMN_TOP_DP = 64f
    const val TITLE_SP = 64
    const val SUBTITLE_SP = 32
    const val SLOGAN_SP = 22
    const val BUTTON_TOP_GAP_DP = 12f
    const val TITLE_SLIDE_DP = 16f
    const val SUBTITLE_SLIDE_DP = 10f
    const val SLOGAN_SLIDE_DP = 8f
    const val BUTTON_SLIDE_DP = 10f
    const val BUTTON_SCALE_FROM = 0.94f
    const val TITLE_SCALE_FROM = 0.96f

    // ---------------------------------------------------------------- audio
    const val SERVO_VOLUME_DEFAULT = 0.35f
    const val STEP_VOLUME_DEFAULT = 0.5f
    const val CONFIRM_VOLUME_DEFAULT = 0.5f
    const val CHIME_VOLUME_DEFAULT = 0.55f
    const val BOOT_VOLUME_DEFAULT = 0.4f
    const val GREET_VOLUME_DEFAULT = 0.45f

    /** Debug overrides supplied through launch Intent extras for deterministic verification. */
    data class DebugOptions(
        val forceReplay: Boolean = false,
        val skipIntro: Boolean = false,
        val autoEnter: Boolean = false,
        val holdSeconds: Float = -1f,
        val transitionHold: Float = -1f,
        val hideBackdrop: Boolean = false,
    )
}
