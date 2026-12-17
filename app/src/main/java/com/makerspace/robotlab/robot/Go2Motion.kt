package com.makerspace.robotlab.robot

import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Leg order used everywhere in the app. */
enum class LegId(val code: String, val nameCn: String, val partPrefix: String) {
    FL("FL", "左前腿", "FL"),
    FR("FR", "右前腿", "FR"),
    RL("RL", "左后腿", "RL"),
    RR("RR", "右后腿", "RR");

    companion object {
        fun ofPrefix(prefix: String): LegId = values().first { it.partPrefix == prefix }
    }
}

data class LegAngles(
    val hipRad: Float,
    val thighRad: Float,
    val calfRad: Float,
)

/**
 * Kinematic pose of the Go2 at one instant.
 * Coordinates: robot root frame, +X forward, +Y up, +Z right (glTF Y-up conversion of MuJoCo).
 */
data class Go2Pose(
    val baseHeight: Float,
    val bodyX: Float,
    val bodyLateralZ: Float,
    val legs: List<LegAngles>,
    val amplitude: Float = 0f,
    val gaitPhase: Float = 0f,
    val legPhase: List<Float> = List(4) { 0f },
    val legStance: List<Boolean> = List(4) { true },
    /** Body pitch about the glTF +Z (right) axis, positive = nose up. */
    val bodyPitchRad: Float = 0f,
) {
    fun leg(leg: LegId): LegAngles = legs[leg.ordinal]
}

enum class MotionClip(val title: String, val duration: Float, val description: String) {
    WALK("行走演示", 5.6f, "站立 → 起步 → 连续行走 → 停止回到站姿"),
    CROUCH("下蹲", 3.2f, "四腿协同屈膝下蹲，再平稳站起"),
    GREET("致意庆祝", 4.2f, "屈膝致意后用四足慢走庆祝"),
}

/**
 * Teaching kinematic motion for the Go2 quadruped. Not a dynamic simulation:
 * it solves 2-link leg IK in the sagittal plane using the real MJCF joint axes and limits.
 */
object Go2Kinematics {
    const val L_THIGH = 0.213f
    const val L_CALF = 0.213f
    const val FOOT_RADIUS = 0.022f
    const val STAND_HEIGHT = 0.27f
    const val CROUCH_HEIGHT = 0.14f
    const val CYCLE_SECONDS = 1.2f
    const val DUTY = 0.75f
    const val LIFT_HEIGHT = 0.055f
    const val STRIDE_ADVANCE = 0.10f // body advance per gait cycle in forward mode

    const val HIP_LIMIT = 1.0472f
    const val CALF_MIN = -2.7227f
    const val CALF_MAX = -0.83776f
    const val FRONT_THIGH_MIN = -1.5708f
    const val FRONT_THIGH_MAX = 3.4907f
    const val BACK_THIGH_MIN = -0.5236f
    const val BACK_THIGH_MAX = 4.5379f

    private const val MIN_REACH = 0.095f
    private const val MAX_REACH = 0.385f

    val gaitOffsets = floatArrayOf(0.0f, 0.5f, 0.75f, 0.25f) // FL, FR, RL, RR (slow four-beat crawl)

    fun standPose(): Go2Pose {
        val legs = LegId.values().map { legIK(it, STAND_HEIGHT, 0f, 0f, 0f) }
        return Go2Pose(
            baseHeight = STAND_HEIGHT,
            bodyX = 0f,
            bodyLateralZ = 0f,
            legs = legs,
        )
    }

    /**
     * Solve hip / thigh / calf angles so that the foot bottom touches [lift] above the ground
     * while the body sits at [baseY]. [footX] is forward offset from the hip joint.
     */
    fun legIK(leg: LegId, baseY: Float, footX: Float, lift: Float, hipAbduct: Float = 0f): LegAngles {
        val targetZ = FOOT_RADIUS + lift - baseY // relative to thigh joint, negative downwards
        val dRaw = sqrt(footX * footX + targetZ * targetZ)
        val d = dRaw.coerceIn(MIN_REACH, MAX_REACH)
        val cosPhi = ((d * d - L_THIGH * L_THIGH - L_CALF * L_CALF) / (2f * L_THIGH * L_CALF))
            .coerceIn(-1f, 1f)
        val phi = (-acos(cosPhi)).coerceIn(CALF_MIN, CALF_MAX)

        // Direction of the target foot from the thigh joint relative to straight-down (-Y).
        val delta = atan2(-footX, -targetZ)
        // Inner link direction offset caused by knee bend.
        val delta0 = atan2(L_CALF * sin(phi), L_THIGH + L_CALF * cos(phi))
        var theta = delta - delta0
        val (thMin, thMax) = if (leg == LegId.FL || leg == LegId.FR) {
            FRONT_THIGH_MIN to FRONT_THIGH_MAX
        } else {
            BACK_THIGH_MIN to BACK_THIGH_MAX
        }
        theta = theta.coerceIn(thMin, thMax)
        val hip = hipAbduct.coerceIn(-HIP_LIMIT, HIP_LIMIT)
        return LegAngles(hipRad = hip, thighRad = theta, calfRad = phi)
    }

    private fun linearRampIntegral(t: Float, t1: Float, t2: Float, t3: Float): Float {
        // amplitude: 0->1 over [0,t1], 1 over [t1,t2], 1->0 over [t2,t3]
        if (t <= 0f) return 0f
        val area1 = 0.5f * t1
        if (t <= t1) return t * t / (2f * t1)
        if (t <= t2) return area1 + (t - t1)
        val area2 = area1 + (t2 - t1)
        val outDur = max(1e-3f, t3 - t2)
        if (t <= t3) {
            val u = t - t2
            return area2 + u - u * u / (2f * outDur)
        }
        val area3 = area2 + 0.5f * outDur
        return area3
    }

    private fun amplitude(t: Float, t1: Float, t2: Float, t3: Float): Float = when {
        t <= 0f -> 0f
        t <= t1 -> t / t1
        t <= t2 -> 1f
        t <= t3 -> 1f - (t - t2) / max(1e-3f, t3 - t2)
        else -> 0f
    }

    private fun walkPose(t: Float, duration: Float, forward: Boolean): Go2Pose {
        val t1 = 0.5f.coerceAtMost(duration * 0.2f)
        val t3 = (duration - 0.15f).coerceAtLeast(t1 + 0.2f)
        val t2 = (duration - 0.95f).coerceIn(t1, t3 - 0.1f)
        val amp = amplitude(t, t1, t2, t3)
        val integral = linearRampIntegral(t, t1, t2, t3)
        val phase = integral / CYCLE_SECONDS
        val bodyX = if (forward) STRIDE_ADVANCE * phase else 0f
        val baseY = STAND_HEIGHT + amp * (-0.004f + 0.006f * sin(4f * Math.PI.toFloat() * phase + 0.7f))
        val lateral = amp * 0.008f * sin(2f * Math.PI.toFloat() * phase)
        val excursion = STRIDE_ADVANCE * DUTY

        val legs = ArrayList<LegAngles>(4)
        val phases = ArrayList<Float>(4)
        val stances = ArrayList<Boolean>(4)
        for (leg in LegId.values()) {
            val p = ((phase + gaitOffsets[leg.ordinal]) % 1f + 1f) % 1f
            phases.add(p)
            val relX: Float
            val lift: Float
            if (p < DUTY) {
                val u = p / DUTY
                relX = amp * excursion * (0.5f - u)
                lift = 0f
                stances.add(true)
            } else {
                val u = (p - DUTY) / (1f - DUTY)
                val ease = smoothStep(u)
                relX = amp * excursion * (-0.5f + ease)
                lift = amp * LIFT_HEIGHT * sin((Math.PI.toFloat() * u))
                stances.add(false)
            }
            legs.add(legIK(leg, baseY, relX, lift))
        }
        return Go2Pose(
            baseHeight = baseY,
            bodyX = bodyX,
            bodyLateralZ = lateral,
            legs = legs,
            amplitude = amp,
            gaitPhase = phase,
            legPhase = phases,
            legStance = stances,
        )
    }

    private fun crouchPulse(t: Float, riseStart: Float, riseEnd: Float, holdEnd: Float, fallEnd: Float): Float {
        return when {
            t <= riseStart -> 0f
            t <= riseEnd -> smoothStep((t - riseStart) / (riseEnd - riseStart))
            t <= holdEnd -> 1f
            t <= fallEnd -> 1f - smoothStep((t - holdEnd) / (fallEnd - holdEnd))
            else -> 0f
        }
    }

    private fun crouchPose(t: Float): Go2Pose {
        val k = crouchPulse(t, 0.4f, 1.5f, 1.9f, 3.0f)
        val baseY = lerpF(STAND_HEIGHT, CROUCH_HEIGHT, k)
        val legs = LegId.values().map { legIK(it, baseY, 0f, 0f) }
        return Go2Pose(baseY, 0f, 0f, legs)
    }

    fun poseFor(clip: MotionClip, time: Float, forward: Boolean): Go2Pose {
        return when (clip) {
            MotionClip.WALK -> walkPose(time, clip.duration, forward)
            MotionClip.CROUCH -> crouchPose(time)
            MotionClip.GREET -> {
                val crouchPart = crouchPulse(time, 0.2f, 0.9f, 1.15f, 1.8f)
                if (time <= 1.8f) {
                    val baseY = lerpF(STAND_HEIGHT, CROUCH_HEIGHT, crouchPart)
                    val legs = LegId.values().map { legIK(it, baseY, 0f, 0f) }
                    Go2Pose(baseY, 0f, 0f, legs)
                } else {
                    walkPose(time - 1.8f, clip.duration - 1.8f, forward = false)
                }
            }
        }
    }
}
