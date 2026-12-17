package com.makerspace.robotlab.intro

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.makerspace.robotlab.brand.BrandStrings
import com.makerspace.robotlab.robot.Go2Kinematics
import com.makerspace.robotlab.robot.Quat4
import com.makerspace.robotlab.robot.RobotRig
import com.makerspace.robotlab.robot.Vec3
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.floor
import kotlin.math.min

/**
 * State machine + timeline driver for the PlayCAD opening.
 * Owns no ECS entities: it reuses RobotRig's single Go2 wrapper, so the same real model
 * transitions into the workspace without reloading or duplicating geometry.
 */
class IntroController(
    context: Context,
    private val rig: RobotRig,
    private val onFinished: () -> Unit = {},
) {
    var active by mutableStateOf(true)
        private set
    var state by mutableStateOf(IntroState.LOADING)
        private set
    var elapsed by mutableFloatStateOf(0f)
        private set
    var robotReady by mutableStateOf(false)
        private set

    var frame by mutableStateOf(
        IntroFrame(
            state = IntroState.LOADING,
            robot = IntroRobotFrame(
                offset = com.makerspace.robotlab.robot.Vec3(0f, IntroConfig.GROUND_Y, IntroConfig.START_Z),
                yawDeg = IntroConfig.ROBOT_YAW_FACING_USER,
                scale = IntroConfig.ROBOT_SCALE,
                pose = Go2Kinematics.standPose(),
                opacity = 0f,
            ),
            ui = IntroUiFrame(skipAlpha = 0f),
        )
    )
        private set

    var transitionProgress by mutableFloatStateOf(0f)
        private set
    var transitionFrame by mutableStateOf<IntroTransitionFrame?>(null)
        private set

    var easterText by mutableStateOf<String?>(null)
        private set
    var easterAlpha by mutableFloatStateOf(0f)
        private set

    private val audio = IntroAudioController(context) { if (rig.isLoaded) rig.wrapper else null }

    private var shadowEntity: Entity? = null
    private var shadowMaterial: UnlitMaterial? = null

    private var playOnLaunch = true
    private var pendingResume: IntroResumeSnapshot? = null
    private var debug = IntroConfig.DebugOptions()
    private var skipRequested = false
    private var autoEntered = false
    private var transitionFrom: IntroRobotFrame? = null
    private var transitionElapsed = 0f
    private var lastStepIndex = -1
    private var servoOn = false
    private var confirmPlayed = false
    private var chimePlayed = false
    private var bootPlayed = false
    private var lastGaitLogAt = -1f
    private var nextEasterMode = 1
    private var easterMode = 0
    private var easterElapsed = -1f
    private var paused = false

    fun configureLaunch(playOnLaunch: Boolean, muted: Boolean, debugOptions: IntroConfig.DebugOptions) {
        this.playOnLaunch = playOnLaunch
        this.debug = debugOptions
        audio.setMuted(muted)
    }

    fun applyDebugOptions(options: IntroConfig.DebugOptions) {
        debug = options
        Log.i(TAG, "debug options: $options")
    }

    fun configureResume(snapshot: IntroResumeSnapshot?) {
        pendingResume = snapshot
    }

    /** Snapshot the running intro before the spatial window is torn down or paused. */
    fun captureSnapshot(): IntroResumeSnapshot? {
        if (!active || state == IntroState.LOADING) return null
        if (state == IntroState.ENTER_WORKSPACE) return null
        return IntroResumeSnapshot(
            elapsed = elapsed,
            state = state,
            easterMode = easterMode,
            easterElapsed = easterElapsed,
            nextEasterMode = nextEasterMode,
            bootPlayed = bootPlayed,
            confirmPlayed = confirmPlayed,
            chimePlayed = chimePlayed,
        )
    }

    fun setMuted(muted: Boolean) {
        audio.setMuted(muted)
    }

    fun setPaused(value: Boolean) {
        paused = value
        if (value) audio.stopServo()
    }

    /** Called once the real Go2 asset has been bound to RobotRig. */
    fun onRobotReady() {
        robotReady = true
        if (skipRequested || debug.skipIntro) {
            skipToWorkspaceNow(fromLoad = true)
            return
        }
        val resume = pendingResume
        pendingResume = null
        if (resume != null && !debug.forceReplay && !debug.skipIntro) {
            restoreFromSnapshot(resume)
            return
        }
        if (!playOnLaunch && !debug.forceReplay) {
            Log.i(TAG, "launch policy skip intro")
            skipToWorkspaceNow(fromLoad = true)
            return
        }
        beginTimeline()
    }

    private fun restoreFromSnapshot(s: IntroResumeSnapshot) {
        active = true
        paused = false
        elapsed = s.elapsed
        state = s.state
        easterMode = s.easterMode
        easterElapsed = s.easterElapsed
        nextEasterMode = s.nextEasterMode
        bootPlayed = s.bootPlayed
        confirmPlayed = s.confirmPlayed
        chimePlayed = s.chimePlayed
        lastStepIndex = -1
        servoOn = false
        autoEntered = false
        ensureStageShadow()
        rig.applySelection(emptySet())
        val f = IntroTimeline.evaluate(elapsed, easterMode, easterElapsed)
        frame = f
        state = f.state
        applyRobot(f.robot)
        if ((state == IntroState.APPROACH || state == IntroState.DECELERATE) &&
            elapsed >= IntroConfig.T_APPROACH_START && elapsed < IntroConfig.T_STOP - 0.06f &&
            IntroTimeline.speedFactor(elapsed) > 0.08f
        ) {
            servoOn = true
            val distanceFade = (1f - IntroTimeline.distanceAt(elapsed) / IntroConfig.APPROACH_DISTANCE).coerceIn(0f, 1f)
            audio.startServo(IntroConfig.SERVO_VOLUME_DEFAULT * (0.55f + 0.75f * distanceFade))
        }
        Log.i(TAG, "intro restored after window resume at t=%.2f state=%s".format(elapsed, state))
    }

    /**
     * Re-attach the intro to a freshly loaded Go2 entity (e.g. PICO emulator recreates the
     * spatial window when returning from Home). Elapsed time / state are preserved — no restart.
     */
    fun onRobotRebound() {
        if (!robotReady || state == IntroState.LOADING) {
            onRobotReady()
            return
        }
        shadowEntity = null
        shadowMaterial = null
        rig.applySelection(emptySet())
        audio.release()
        ensureStageShadow()
        lastStepIndex = -1
        servoOn = false
        if (state == IntroState.ENTER_WORKSPACE) {
            transitionFrame?.let { applyRobot(it.robot) }
        } else {
            applyRobot(frame.robot)
        }
        if ((state == IntroState.APPROACH || state == IntroState.DECELERATE) &&
            elapsed >= IntroConfig.T_APPROACH_START && elapsed < IntroConfig.T_STOP - 0.06f &&
            IntroTimeline.speedFactor(elapsed) > 0.08f
        ) {
            servoOn = true
            val distanceFade = (1f - IntroTimeline.distanceAt(elapsed) / IntroConfig.APPROACH_DISTANCE).coerceIn(0f, 1f)
            audio.startServo(IntroConfig.SERVO_VOLUME_DEFAULT * (0.55f + 0.75f * distanceFade))
        }
        Log.i(TAG, "intro rebound at t=%.2f state=%s (no restart)".format(elapsed, state))
    }

    private fun beginTimeline() {
        active = true
        paused = false
        elapsed = 0f
        transitionProgress = 0f
        transitionFrame = null
        skipRequested = false
        autoEntered = false
        transitionFrom = null
        lastStepIndex = -1
        servoOn = false
        confirmPlayed = false
        chimePlayed = false
        bootPlayed = false
        lastGaitLogAt = -1f
        clearEaster()
        ensureStageShadow()
        rig.applySelection(emptySet())
        val f = IntroTimeline.evaluate(0f)
        frame = f
        state = IntroState.REVEAL
        applyRobot(f.robot)
        if (!bootPlayed) {
            bootPlayed = true
            audio.playBoot()
        }
        Log.i(TAG, "intro started (reveal -> approach -> stop -> greeting -> brand -> ready)")
    }

    /** Replay the full intro from the workspace (triggered from Settings or debug). */
    fun startReplay() {
        if (!rig.isLoaded) return
        audio.release()
        beginTimeline()
    }

    fun update(dt: Float) {
        if (!active || paused) return
        if (state == IntroState.LOADING) return
        if (state == IntroState.ENTER_WORKSPACE) {
            updateTransition(dt)
            return
        }
        val stepDt = if (!active) 0f else min(dt, 0.05f)
        val prev = elapsed
        val effective = if (debug.holdSeconds >= 0f) {
            val remaining = debug.holdSeconds - elapsed
            if (remaining <= 0f) 0f else min(stepDt, remaining)
        } else {
            stepDt
        }
        elapsed = (elapsed + effective).coerceAtMost(600f)
        handleAudio(prev, elapsed)
        updateEaster(effective)
        val f = IntroTimeline.evaluate(elapsed, easterMode, easterElapsed)
        if (f.state != state) {
            Log.i(TAG, "state=${f.state} t=%.2f z=%.2f yaw=%.1f pitch=%.3f".format(elapsed, f.robot.offset.z, f.robot.yawDeg, f.robot.pose.bodyPitchRad))
        }
        frame = f
        state = f.state
        applyRobot(f.robot)
        if ((f.state == IntroState.APPROACH || f.state == IntroState.DECELERATE) &&
            (lastGaitLogAt < 0f || elapsed - lastGaitLogAt >= 0.30f)
        ) {
            lastGaitLogAt = elapsed
            val p = f.robot.pose
            val fl = p.legs.getOrNull(0)
            val fr = p.legs.getOrNull(1)
            Log.i(
                TAG,
                "gait t=%.2f speed=%.2f phase=%.2f z=%.3f stance=%s FL=(%.2f,%.2f,%.2f) FR=(%.2f,%.2f,%.2f) pitch=%.3f".format(
                    elapsed,
                    IntroTimeline.speedFactor(elapsed),
                    p.gaitPhase,
                    f.robot.offset.z,
                    p.legStance.joinToString("") { if (it) "S" else "W" },
                    fl?.hipRad ?: 0f, fl?.thighRad ?: 0f, fl?.calfRad ?: 0f,
                    fr?.hipRad ?: 0f, fr?.thighRad ?: 0f, fr?.calfRad ?: 0f,
                    p.bodyPitchRad,
                ),
            )
        }
        if (state == IntroState.READY && !autoEntered && (debug.autoEnter ||
            (debug.holdSeconds < 0f && elapsed >= IntroConfig.T_READY + 1.6f && easterMode == 0))) {
            autoEntered = true
            startEnterWorkspace()
        }
    }

    private fun handleAudio(prev: Float, now: Float) {
        // Servo loop starts with the trot and stops when the robot settles.
        val approachStart = IntroConfig.T_APPROACH_START
        val stopEnd = IntroConfig.T_STOP - 0.06f
        val speed = IntroTimeline.speedFactor(now)
        if (!servoOn && now >= approachStart && now < stopEnd && speed > 0.08f) {
            servoOn = true
            val distanceFade = (1f - IntroTimeline.distanceAt(now) / IntroConfig.APPROACH_DISTANCE).coerceIn(0f, 1f)
            val vol = IntroConfig.SERVO_VOLUME_DEFAULT * (0.55f + 0.75f * distanceFade)
            audio.startServo(vol)
        } else if (servoOn && (now >= stopEnd || speed <= 0.06f)) {
            servoOn = false
            audio.stopServo()
        }
        // Footstep / touchdown events: two diagonal touchdowns per trot cycle.
        if (now >= approachStart && now < IntroConfig.T_STOP) {
            val idx = floor(IntroTimeline.gaitPhase(now) * 2f).toInt()
            if (lastStepIndex < 0) {
                lastStepIndex = idx
            } else if (idx != lastStepIndex) {
                lastStepIndex = idx
                if (speed > 0.09f) audio.playStep(idx)
            }
        }
        if (prev < IntroConfig.T_STOP && now >= IntroConfig.T_STOP && !confirmPlayed) {
            confirmPlayed = true
            stopServo()
            audio.playConfirm()
        }
        if (prev < IntroConfig.T_TITLE_START && now >= IntroConfig.T_TITLE_START && !chimePlayed) {
            chimePlayed = true
            audio.playBrandChime()
        }
    }

    private fun stopServo() {
        servoOn = false
        audio.stopServo()
    }

    private fun applyRobot(robot: IntroRobotFrame) {
        if (!rig.isLoaded) return
        rig.applyIntroTransform(robot.offset, robot.yawDeg, robot.scale, robot.pose)
        rig.setModelOpacity(robot.opacity)
        updateStageShadow(robot, visible = state != IntroState.ENTER_WORKSPACE)
    }

    private fun ensureStageShadow() {
        if (shadowEntity != null) return
        val content = rig.content ?: return
        try {
            val mesh = MeshResource.createSphere(0.5f)
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT)
            mat.setBaseColor(Color4(0f, 0f, 0f, 1f))
            mat.setOpacity(0.36f)
            val e = Entity()
            e.setName("intro_contact_shadow")
            e.components.set(TransformComponent())
            e.components.set(ModelComponent(mesh, mat))
            content.addEntity(e)
            shadowEntity = e
            shadowMaterial = mat
        } catch (t: Throwable) {
            Log.w(TAG, "stage shadow unavailable: ${t.message}")
        }
    }

    private fun updateStageShadow(robot: IntroRobotFrame, visible: Boolean) {
        val e = shadowEntity ?: return
        e.enabled = visible && robot.opacity > 0.03f
        if (!e.enabled) return
        val tc = e.components[TransformComponent::class.java] ?: return
        val s = robot.scale
        tc.position = Vector3(robot.offset.x, IntroConfig.GROUND_Y - 0.004f, robot.offset.z + 0.03f * s)
        val q = Quat4.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(robot.yawDeg.toDouble()).toFloat())
        tc.quaternion = Quat(q.x, q.y, q.z, q.w)
        tc.scaleVector = Vector3(0.35f * s, 0.004f, 0.58f * s)
        try {
            shadowMaterial?.setOpacity(0.36f * robot.opacity.coerceIn(0f, 1f))
        } catch (_: Throwable) {
        }
    }

    private fun hideStageShadow() {
        shadowEntity?.enabled = false
    }

    // ---------------------------------------------------------------- Easter egg (P2)

    fun onRobotTapped() {
        if (!active || state != IntroState.READY) return
        if (easterElapsed >= 0f && easterElapsed < IntroConfig.EASTER_DURATION) return
        easterMode = nextEasterMode
        nextEasterMode = if (nextEasterMode == 1) 2 else 1
        easterElapsed = 0f
        easterText = if (easterMode == 1) BrandStrings.INTRO_EASTER_HELLO else BrandStrings.INTRO_EASTER_HAPPY
        easterAlpha = 0f
        audio.playGreet()
        Log.i(TAG, "easter egg triggered mode=$easterMode")
    }

    private fun updateEaster(dt: Float) {
        if (easterMode == 0 || easterElapsed < 0f) return
        easterElapsed += dt
        val t = easterElapsed
        val dur = IntroConfig.EASTER_DURATION
        if (t >= dur) {
            clearEaster()
            return
        }
        val fadeIn = smooth(t / 0.18f)
        val fadeOut = 1f - smooth((t - (dur - 0.35f)) / 0.35f)
        easterAlpha = min(fadeIn, fadeOut).coerceIn(0f, 1f)
    }

    private fun clearEaster() {
        easterMode = 0
        easterElapsed = -1f
        easterText = null
        easterAlpha = 0f
    }

    private fun smooth(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    // ---------------------------------------------------------------- enter / skip / transition

    fun startEnterWorkspace() {
        if (!active || state == IntroState.ENTER_WORKSPACE || state == IntroState.LOADING) return
        if (elapsed < IntroConfig.T_BUTTON_START) return
        clearEaster()
        stopServo()
        audio.release()
        transitionFrom = frame.robot
        transitionElapsed = 0f
        transitionProgress = 0f
        state = IntroState.ENTER_WORKSPACE
        val tf = IntroTransition.evaluate(0f, frame.robot)
        transitionFrame = tf
        applyRobot(tf.robot)
        Log.i(TAG, "enter workspace transition started duration=${IntroConfig.TRANSITION_DURATION}s")
    }

    private fun updateTransition(dt: Float) {
        val from = transitionFrom ?: return
        val p = if (debug.transitionHold >= 0f) {
            debug.transitionHold.coerceIn(0f, 1f)
        } else {
            transitionElapsed += dt
            (transitionElapsed / IntroConfig.TRANSITION_DURATION).coerceIn(0f, 1f)
        }
        val tf = IntroTransition.evaluate(p, from)
        transitionFrame = tf
        transitionProgress = p
        applyRobot(tf.robot)
        if (tf.complete) {
            finishToWorkspace()
        }
    }

    private fun finishToWorkspace() {
        rig.applyIntroTransform(
            RobotRig.WORKSPACE_OFFSET,
            RobotRig.WORKSPACE_YAW,
            RobotRig.WORKSPACE_SCALE,
            Go2Kinematics.standPose(),
        )
        rig.setModelOpacity(1f)
        rig.applySelection(emptySet())
        hideStageShadow()
        active = false
        state = IntroState.READY
        transitionFrame = null
        transitionProgress = 1f
        audio.release()
        PlayCADSession.introSnapshot = null
        Log.i(TAG, "workspace entered")
        onFinished()
    }

    fun skipIntro() {
        if (!active && state != IntroState.LOADING) return
        if (!robotReady || !rig.isLoaded) {
            skipRequested = true
            Log.i(TAG, "skip requested during loading")
            return
        }
        skipToWorkspaceNow(fromLoad = false)
    }

    private fun skipToWorkspaceNow(fromLoad: Boolean) {
        transitionFrame = null
        transitionProgress = 1f
        clearEaster()
        stopServo()
        audio.release()
        if (rig.isLoaded) {
            rig.applyIntroTransform(
                RobotRig.WORKSPACE_OFFSET,
                RobotRig.WORKSPACE_YAW,
                RobotRig.WORKSPACE_SCALE,
                Go2Kinematics.standPose(),
            )
            rig.setModelOpacity(1f)
            rig.applySelection(emptySet())
        }
        hideStageShadow()
        active = false
        state = IntroState.READY
        elapsed = IntroConfig.T_READY
        PlayCADSession.introSnapshot = null
        Log.i(TAG, if (fromLoad) "intro skipped at launch" else "intro skipped by user")
        onFinished()
    }

    /** Load failure fallback: let the user enter the workspace UI even without the 3D robot. */
    fun degradeToWorkspace() {
        clearEaster()
        stopServo()
        hideStageShadow()
        audio.release()
        transitionFrame = null
        transitionProgress = 1f
        active = false
        state = IntroState.READY
        elapsed = IntroConfig.T_READY
        Log.w(TAG, "degraded to workspace without robot model")
        onFinished()
    }

    fun onDispose() {
        audio.release()
        try {
            shadowEntity?.removeFromParent()
            shadowEntity?.destroy()
        } catch (_: Throwable) {
        }
        shadowEntity = null
        shadowMaterial = null
    }

    companion object {
        private const val TAG = "PlayCADIntro"
    }
}
