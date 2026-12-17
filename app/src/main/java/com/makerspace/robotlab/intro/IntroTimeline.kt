package com.makerspace.robotlab.intro

import com.makerspace.robotlab.robot.Go2Kinematics
import com.makerspace.robotlab.robot.Go2Pose
import com.makerspace.robotlab.robot.LegAngles
import com.makerspace.robotlab.robot.LegId
import com.makerspace.robotlab.robot.Vec3
import com.makerspace.robotlab.robot.lerpF
import com.makerspace.robotlab.robot.smoothStep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class IntroRobotFrame(
    val offset: Vec3,
    val yawDeg: Float,
    val scale: Float,
    val pose: Go2Pose,
    val opacity: Float = 1f,
)

data class IntroUiFrame(
    val skipAlpha: Float = 1f,
    val titleAlpha: Float = 0f,
    val titleScale: Float = IntroConfig.TITLE_SCALE_FROM,
    val titleOffsetY: Float = IntroConfig.TITLE_SLIDE_DP,
    val subtitleAlpha: Float = 0f,
    val subtitleOffsetY: Float = IntroConfig.SUBTITLE_SLIDE_DP,
    val sloganAlpha: Float = 0f,
    val sloganOffsetY: Float = IntroConfig.SLOGAN_SLIDE_DP,
    val buttonAlpha: Float = 0f,
    val buttonScale: Float = IntroConfig.BUTTON_SCALE_FROM,
    val buttonOffsetY: Float = IntroConfig.BUTTON_SLIDE_DP,
)

data class IntroFrame(
    val state: IntroState,
    val robot: IntroRobotFrame,
    val ui: IntroUiFrame,
)

/**
 * Frame-rate independent timeline for the PlayCAD opening.
 * The clock is driven by real frame timestamps in IntroController, never by frame counts.
 */
object IntroTimeline {

    // Trot offsets for LegId order [FL, FR, RL, RR]: diagonal pairs move together.
    private val trotOffsets = floatArrayOf(0.0f, 0.5f, 0.5f, 0.0f)

    /** Smooth accelerate -> cruise -> decelerate speed profile, normalised to the travel distance. */
    private class SpeedProfile {
        private val dt = 0.002f
        private val t0 = IntroConfig.T_APPROACH_START
        private val t1 = IntroConfig.T_STOP
        private val samples: FloatArray
        private val area: Float
        val totalDistance = IntroConfig.APPROACH_DISTANCE

        init {
            val n = ((t1 - t0) / dt).toInt() + 2
            samples = FloatArray(n)
            var acc = 0f
            for (i in 0 until n) {
                val t = t0 + i * dt
                samples[i] = acc
                acc += rawFactor(t) * dt
            }
            area = acc.coerceAtLeast(1e-5f)
        }

        private fun rawFactor(t: Float): Float {
            return when {
                t <= IntroConfig.T_APPROACH_START -> 0f
                t < IntroConfig.T_APPROACH_ACCEL_END -> smoothStep(
                    (t - IntroConfig.T_APPROACH_START) /
                        (IntroConfig.T_APPROACH_ACCEL_END - IntroConfig.T_APPROACH_START)
                )
                t <= IntroConfig.T_DECEL_START -> 1f
                t < IntroConfig.T_STOP -> 1f - smoothStep(
                    (t - IntroConfig.T_DECEL_START) /
                        (IntroConfig.T_STOP - IntroConfig.T_DECEL_START)
                )
                else -> 0f
            }
        }

        fun speedFactor(t: Float): Float = rawFactor(t.coerceIn(t0, t1))

        fun speedMetersPerSecond(t: Float): Float = totalDistance * speedFactor(t) / area

        fun distance(t: Float): Float {
            if (t <= t0) return 0f
            if (t >= t1) return totalDistance
            val idxF = (t - t0) / dt
            val i = idxF.toInt().coerceIn(0, samples.size - 2)
            val f = idxF - i
            val cum = samples[i] + (samples[i + 1] - samples[i]) * f
            return totalDistance * (cum / area).coerceIn(0f, 1f)
        }
    }

    private val profile = SpeedProfile()

    fun stateAt(elapsed: Float): IntroState = when {
        elapsed < IntroConfig.T_REVEAL_END -> IntroState.REVEAL
        elapsed < IntroConfig.T_DECEL_START -> IntroState.APPROACH
        elapsed < IntroConfig.T_STOP -> IntroState.DECELERATE
        elapsed < IntroConfig.T_GREET_END -> IntroState.GREETING
        elapsed < IntroConfig.T_READY -> IntroState.BRAND_REVEAL
        else -> IntroState.READY
    }

    /** Gait cycle phase (in cycles) at timeline time [elapsed] — distance-driven so stance feet stay planted. */
    fun gaitPhase(elapsed: Float): Float {
        val d = profile.distance(elapsed)
        return d / IntroConfig.STRIDE_LENGTH
    }

    fun speedFactor(elapsed: Float): Float = profile.speedFactor(elapsed)

    fun distanceAt(elapsed: Float): Float = profile.distance(elapsed)

    fun evaluate(
        elapsed: Float,
        easterMode: Int = 0,
        easterElapsed: Float = -1f,
    ): IntroFrame {
        val state = stateAt(elapsed)
        val robot = robotFrame(elapsed, state, easterMode, easterElapsed)
        return IntroFrame(state = state, robot = robot, ui = uiFrame(elapsed, state))
    }

    private fun robotFrame(
        elapsed: Float,
        state: IntroState,
        easterMode: Int,
        easterElapsed: Float,
    ): IntroRobotFrame {
        return when (state) {
            IntroState.REVEAL -> {
                val fade = smoothStep(((elapsed - 0.04f) / IntroConfig.REVEAL_FADE_DURATION).coerceIn(0f, 1f))
                val wake = smoothStep((elapsed / IntroConfig.T_REVEAL_END).coerceIn(0f, 1f))
                // A subtle power-up crouch settles into the stand pose while the silhouette fades in.
                val pose = standWithPitch(pitch = -0.018f * (1f - wake), heightOffset = -0.012f * (1f - wake))
                IntroRobotFrame(
                    offset = Vec3(0f, IntroConfig.GROUND_Y, IntroConfig.START_Z),
                    yawDeg = IntroConfig.ROBOT_YAW_FACING_USER,
                    scale = IntroConfig.ROBOT_SCALE,
                    pose = pose,
                    opacity = fade,
                )
            }
            IntroState.APPROACH, IntroState.DECELERATE -> {
                val d = profile.distance(elapsed)
                val sf = profile.speedFactor(elapsed)
                IntroRobotFrame(
                    offset = Vec3(0f, IntroConfig.GROUND_Y, IntroConfig.START_Z + d),
                    yawDeg = IntroConfig.ROBOT_YAW_FACING_USER,
                    scale = IntroConfig.ROBOT_SCALE,
                    pose = trotPose(distance = d, speedFactor = sf),
                    opacity = 1f,
                )
            }
            IntroState.GREETING -> {
                val local = (elapsed - IntroConfig.T_STOP)
                val look = smoothStep((local / (IntroConfig.T_LOOK_UP_END - IntroConfig.T_STOP)).coerceIn(0f, 1f))
                val dipU = (local / 0.30f).coerceIn(0f, 1f)
                val dip = sin(PI.toFloat() * dipU)
                IntroRobotFrame(
                    offset = Vec3(0f, IntroConfig.GROUND_Y, IntroConfig.STOP_Z),
                    yawDeg = IntroConfig.ROBOT_YAW_FACING_USER,
                    scale = IntroConfig.ROBOT_SCALE,
                    pose = alertPose(look = look, dip = dip, time = elapsed),
                    opacity = 1f,
                )
            }
            IntroState.BRAND_REVEAL, IntroState.READY -> {
                val local = elapsed - IntroConfig.T_GREET_END
                val (easterPitch, easterHeight, easterYaw) = easterOffset(easterMode, easterElapsed)
                val pose = idlePose(
                    time = local,
                    extraPitch = easterPitch,
                    extraHeight = easterHeight,
                )
                val sway = IntroConfig.IDLE_YAW_SWAY_DEG * sin((2f * PI.toFloat() * local) / IntroConfig.IDLE_WEIGHT_PERIOD)
                IntroRobotFrame(
                    offset = Vec3(0f, IntroConfig.GROUND_Y, IntroConfig.STOP_Z),
                    yawDeg = IntroConfig.ROBOT_YAW_FACING_USER + sway + easterYaw,
                    scale = IntroConfig.ROBOT_SCALE,
                    pose = pose,
                    opacity = 1f,
                )
            }
            IntroState.LOADING, IntroState.ENTER_WORKSPACE -> IntroRobotFrame(
                offset = Vec3(0f, IntroConfig.GROUND_Y, IntroConfig.STOP_Z),
                yawDeg = IntroConfig.ROBOT_YAW_FACING_USER,
                scale = IntroConfig.ROBOT_SCALE,
                pose = Go2Kinematics.standPose(),
                opacity = 1f,
            )
        }
    }

    private fun easterOffset(mode: Int, easterElapsed: Float): Triple<Float, Float, Float> {
        if (mode == 0 || easterElapsed < 0f || easterElapsed > IntroConfig.EASTER_DURATION) {
            return Triple(0f, 0f, 0f)
        }
        return if (mode == 1) {
            // Gentle mechanical bow: nose dips, body settles, then rises back.
            val rise = smoothStep((easterElapsed / 0.22f).coerceIn(0f, 1f))
            val fall = 1f - smoothStep(((easterElapsed - 1.05f) / 0.50f).coerceIn(0f, 1f))
            val bow = rise * fall
            Triple(-IntroConfig.EASTER_BOW_PITCH * bow, -IntroConfig.EASTER_BOW_LIFT * bow, 0f)
        } else {
            // Short happy idle: two little bounces with a tiny yaw wiggle, feet stay planted.
            val env = smoothStep((easterElapsed / 0.16f).coerceIn(0f, 1f)) *
                (1f - smoothStep(((easterElapsed - 1.05f) / 0.45f).coerceIn(0f, 1f)))
            val bounce = (0.5f - 0.5f * cos((2f * PI.toFloat() * easterElapsed) / 0.55f)) * env
            val wiggle = sin((2f * PI.toFloat() * easterElapsed) / 0.9f) * 5f * env
            Triple(0.020f * bounce, IntroConfig.EASTER_HAPPY_BOUNCE * bounce, wiggle)
        }
    }

    private fun uiFrame(elapsed: Float, state: IntroState): IntroUiFrame {
        if (state != IntroState.BRAND_REVEAL && state != IntroState.READY) {
            return IntroUiFrame(skipAlpha = 1f)
        }
        val titleT = ((elapsed - IntroConfig.T_TITLE_START) / IntroConfig.TITLE_DURATION).coerceIn(0f, 1f)
        val subT = ((elapsed - IntroConfig.T_SUBTITLE_START) / IntroConfig.SUBTITLE_DURATION).coerceIn(0f, 1f)
        val sloganT = ((elapsed - IntroConfig.T_SLOGAN_START) / IntroConfig.SLOGAN_DURATION).coerceIn(0f, 1f)
        val btnT = ((elapsed - IntroConfig.T_BUTTON_START) / IntroConfig.BUTTON_DURATION).coerceIn(0f, 1f)
        return IntroUiFrame(
            skipAlpha = 1f,
            titleAlpha = smoothStep(titleT),
            titleScale = lerpF(IntroConfig.TITLE_SCALE_FROM, 1f, easeOutCubic(titleT)),
            titleOffsetY = IntroConfig.TITLE_SLIDE_DP * (1f - easeOutCubic(titleT)),
            subtitleAlpha = smoothStep(subT),
            subtitleOffsetY = IntroConfig.SUBTITLE_SLIDE_DP * (1f - easeOutCubic(subT)),
            sloganAlpha = smoothStep(sloganT),
            sloganOffsetY = IntroConfig.SLOGAN_SLIDE_DP * (1f - easeOutCubic(sloganT)),
            buttonAlpha = smoothStep(btnT),
            buttonScale = lerpF(IntroConfig.BUTTON_SCALE_FROM, 1f, easeOutCubic(btnT)),
            buttonOffsetY = IntroConfig.BUTTON_SLIDE_DP * (1f - easeOutCubic(btnT)),
        )
    }

    private fun easeOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        val inv = 1f - c
        return 1f - inv * inv * inv
    }

    // ================================================================ poses

    /** Real four-beat diagonal trot (FL+RR together, FR+RL together) solved with Go2 joint limits. */
    fun trotPose(distance: Float, speedFactor: Float): Go2Pose {
        val phase = distance / IntroConfig.STRIDE_LENGTH
        val amp = smoothStep((speedFactor / 0.16f).coerceIn(0f, 1f))
        val twoPi = 2f * PI.toFloat()
        val baseY = Go2Kinematics.STAND_HEIGHT +
            amp * IntroConfig.BODY_BOB_AMPLITUDE * sin(4f * PI.toFloat() * phase + 0.5f)
        val pitch = amp * IntroConfig.BODY_PITCH_AMPLITUDE * sin(4f * PI.toFloat() * phase + 0.7f)
        val legs = ArrayList<LegAngles>(4)
        val stances = ArrayList<Boolean>(4)
        val phases = ArrayList<Float>(4)
        for (leg in LegId.values()) {
            val p = ((phase + trotOffsets[leg.ordinal]) % 1f + 1f) % 1f
            phases.add(p)
            val relX: Float
            val lift: Float
            if (p < IntroConfig.TROT_DUTY) {
                val u = p / IntroConfig.TROT_DUTY
                relX = amp * IntroConfig.STRIDE_LENGTH * IntroConfig.TROT_DUTY * (0.5f - u)
                lift = 0f
                stances.add(true)
            } else {
                val u = (p - IntroConfig.TROT_DUTY) / (1f - IntroConfig.TROT_DUTY)
                relX = amp * IntroConfig.STRIDE_LENGTH * IntroConfig.TROT_DUTY * (-0.5f + smoothStep(u))
                lift = amp * IntroConfig.TROT_LIFT * sin(PI.toFloat() * u)
                stances.add(false)
            }
            val hipX = if (leg == LegId.FL || leg == LegId.FR) IntroConfig.HIP_X_FRONT else IntroConfig.HIP_X_REAR
            // Compensate body pitch so the feet remain on the floor plane.
            val baseYEff = baseY + hipX * sin(pitch)
            legs.add(Go2Kinematics.legIK(leg, baseYEff, relX, lift))
        }
        return Go2Pose(
            baseHeight = baseY,
            bodyX = 0f,
            bodyLateralZ = 0f,
            legs = legs,
            amplitude = amp,
            gaitPhase = phase,
            legPhase = phases,
            legStance = stances,
            bodyPitchRad = pitch,
        )
    }

    private fun standWithPitch(pitch: Float, heightOffset: Float): Go2Pose {
        val baseY = Go2Kinematics.STAND_HEIGHT + heightOffset
        val legs = LegId.values().map { leg ->
            val hipX = if (leg == LegId.FL || leg == LegId.FR) IntroConfig.HIP_X_FRONT else IntroConfig.HIP_X_REAR
            Go2Kinematics.legIK(leg, baseY + hipX * sin(pitch), 0f, 0f)
        }
        return Go2Pose(baseHeight = baseY, bodyX = 0f, bodyLateralZ = 0f, legs = legs, bodyPitchRad = pitch)
    }

    private fun alertPose(look: Float, dip: Float, time: Float): Go2Pose {
        val pitch = IntroConfig.GREET_PITCH * look + IntroConfig.STOP_DIP_PITCH * dip
        val baseY = Go2Kinematics.STAND_HEIGHT + IntroConfig.GREET_LIFT * look - 0.010f * dip
        val legs = LegId.values().map { leg ->
            val front = leg == LegId.FL || leg == LegId.FR
            val hipX = if (front) IntroConfig.HIP_X_FRONT else IntroConfig.HIP_X_REAR
            val footX = look * (if (front) IntroConfig.GREET_FRONT_FOOT_X else IntroConfig.GREET_REAR_FOOT_X)
            Go2Kinematics.legIK(leg, baseY + hipX * sin(pitch), footX, 0f)
        }
        return Go2Pose(baseHeight = baseY, bodyX = 0f, bodyLateralZ = 0f, legs = legs, bodyPitchRad = pitch)
    }

    private fun idlePose(time: Float, extraPitch: Float, extraHeight: Float): Go2Pose {
        val twoPi = 2f * PI.toFloat()
        val breath = sin((twoPi * time) / IntroConfig.IDLE_BREATH_PERIOD)
        val slow = sin((twoPi * time) / IntroConfig.IDLE_WEIGHT_PERIOD)
        val pitch = IntroConfig.IDLE_ALERT_PITCH + IntroConfig.IDLE_PITCH_BREATH * breath + extraPitch
        val baseY = Go2Kinematics.STAND_HEIGHT + IntroConfig.IDLE_ALERT_LIFT +
            IntroConfig.IDLE_BREATH_AMPLITUDE * breath + extraHeight
        val lateral = IntroConfig.IDLE_WEIGHT_SHIFT_Z * slow
        val legs = LegId.values().map { leg ->
            val front = leg == LegId.FL || leg == LegId.FR
            val hipX = if (front) IntroConfig.HIP_X_FRONT else IntroConfig.HIP_X_REAR
            val footX = if (front) IntroConfig.GREET_FRONT_FOOT_X else IntroConfig.GREET_REAR_FOOT_X
            Go2Kinematics.legIK(leg, baseY + hipX * sin(pitch), footX, 0f)
        }
        return Go2Pose(
            baseHeight = baseY,
            bodyX = 0f,
            bodyLateralZ = lateral,
            legs = legs,
            bodyPitchRad = pitch,
        )
    }

    /** Blend two poses (leg angles / height / pitch) — used by the workspace transition. */
    fun lerpPose(a: Go2Pose, b: Go2Pose, t: Float): Go2Pose {
        val k = t.coerceIn(0f, 1f)
        val legs = ArrayList<LegAngles>(4)
        for (i in 0 until 4) {
            val la = a.legs.getOrElse(i) { LegAngles(0f, 0.95f, -1.9f) }
            val lb = b.legs.getOrElse(i) { LegAngles(0f, 0.95f, -1.9f) }
            legs.add(
                LegAngles(
                    hipRad = lerpF(la.hipRad, lb.hipRad, k),
                    thighRad = lerpF(la.thighRad, lb.thighRad, k),
                    calfRad = lerpF(la.calfRad, lb.calfRad, k),
                )
            )
        }
        return Go2Pose(
            baseHeight = lerpF(a.baseHeight, b.baseHeight, k),
            bodyX = lerpF(a.bodyX, b.bodyX, k),
            bodyLateralZ = lerpF(a.bodyLateralZ, b.bodyLateralZ, k),
            legs = legs,
            bodyPitchRad = lerpF(a.bodyPitchRad, b.bodyPitchRad, k),
        )
    }

    @Suppress("unused")
    private fun smoothAbs(x: Float) = abs(x)
}
