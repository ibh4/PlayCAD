package com.makerspace.robotlab.intro

import com.makerspace.robotlab.robot.Go2Kinematics
import com.makerspace.robotlab.robot.Vec3
import com.makerspace.robotlab.robot.lerpF
import com.makerspace.robotlab.robot.lerpV
import com.makerspace.robotlab.robot.smoothStep

/** Workspace chrome opacity multipliers while the intro dissolves into the workbench. */
data class WorkspaceChromeAlpha(
    val header: Float = 1f,
    val library: Float = 1f,
    val rightPanel: Float = 1f,
    val bottomBar: Float = 1f,
) {
    companion object {
        val FULL = WorkspaceChromeAlpha()
    }
}

data class IntroTransitionFrame(
    val robot: IntroRobotFrame,
    val brandOutAlpha: Float,
    val brandOutScale: Float,
    val brandOutOffsetY: Float,
    val introBackdropAlpha: Float,
    val skipAlpha: Float,
    val chrome: WorkspaceChromeAlpha,
    val complete: Boolean,
)

/**
 * Continuous spatial transition from the intro robot position to the workspace display pose.
 * Uses a single persistent Go2 entity — no duplicate model / black-screen swap.
 */
object IntroTransition {
    // First thumbnail centre in the 1920dp volumetric window, corrected for foot pivot.
    private val tileOffset = Vec3(-.336f,.227f,.01f)
    private const val tileYaw = -36f
    private const val tileScale = .315f


    fun evaluate(progressRaw: Float, from: IntroRobotFrame): IntroTransitionFrame {
        val p = progressRaw.coerceIn(0f, 1f)
        val k = smoothStep((p / .92f).coerceAtMost(1f))
        val stand = Go2Kinematics.standPose()
        val robot = if (p >= 1f) {
            IntroRobotFrame(
                offset = tileOffset,
                yawDeg = tileYaw,
                scale = tileScale,
                pose = stand,
                opacity = 1f - fadeIn(p,.86f,.14f),
            )
        } else {
            val poseBlend = smoothStep((p / 0.85f).coerceIn(0f, 1f))
            IntroRobotFrame(
                offset = lerpV(from.offset, tileOffset, k),
                yawDeg = lerpF(from.yawDeg, tileYaw, k),
                scale = lerpF(from.scale, tileScale, k),
                pose = IntroTimeline.lerpPose(from.pose, stand, poseBlend),
                opacity = 1f - fadeIn(p,.86f,.14f),
            )
        }
        val brandOut = 1f - smoothStep((p / IntroConfig.TRANSITION_TITLE_FADE).coerceIn(0f, 1f))
        val introBackdrop = 1f - smoothStep((p / IntroConfig.TRANSITION_INTRO_FADE).coerceIn(0f, 1f))
        return IntroTransitionFrame(
            robot = robot,
            brandOutAlpha = brandOut,
            brandOutScale = lerpF(1f, 0.92f, smoothStep((p / 0.55f).coerceIn(0f, 1f))),
            brandOutOffsetY = -18f * smoothStep((p / 0.5f).coerceIn(0f, 1f)),
            introBackdropAlpha = introBackdrop,
            skipAlpha = 1f - smoothStep((p / 0.2f).coerceIn(0f, 1f)),
            chrome = WorkspaceChromeAlpha(
                header = fadeIn(p, IntroConfig.TRANSITION_HEADER_START, IntroConfig.TRANSITION_HEADER_DURATION),
                library = fadeIn(p, IntroConfig.TRANSITION_LIBRARY_START, IntroConfig.TRANSITION_LIBRARY_DURATION),
                rightPanel = fadeIn(p, IntroConfig.TRANSITION_RIGHT_START, IntroConfig.TRANSITION_RIGHT_DURATION),
                bottomBar = fadeIn(p, IntroConfig.TRANSITION_BOTTOM_START, IntroConfig.TRANSITION_BOTTOM_DURATION),
            ),
            complete = p >= 1f,
        )
    }

    private fun fadeIn(p: Float, start: Float, dur: Float): Float =
        smoothStep(((p - start) / dur.coerceAtLeast(0.001f)).coerceIn(0f, 1f))

    @Suppress("unused")
    private fun unusedVec() = Vec3(0f, 0f, 0f)
}
