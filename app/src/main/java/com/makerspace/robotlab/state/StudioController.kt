package com.makerspace.robotlab.state

import com.makerspace.robotlab.gallery.attachHandle
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.makerspace.robotlab.brand.BrandStrings
import com.makerspace.robotlab.data.Go2Catalog
import com.makerspace.robotlab.data.MountValidation
import com.makerspace.robotlab.data.RobotAssembly
import com.makerspace.robotlab.gallery.GalleryCatalog
import com.makerspace.robotlab.gallery.LessonPart
import com.makerspace.robotlab.gallery.lessons
import com.makerspace.robotlab.intro.IntroConfig
import com.makerspace.robotlab.intro.IntroController
import com.makerspace.robotlab.intro.IntroState
import com.makerspace.robotlab.intro.PlayCADSession
import com.makerspace.robotlab.robot.ExplodeScope
import com.makerspace.robotlab.robot.Go2Kinematics
import com.makerspace.robotlab.robot.Go2Pose
import com.makerspace.robotlab.robot.LegAngles
import com.makerspace.robotlab.robot.LegId
import com.makerspace.robotlab.robot.MotionClip
import com.makerspace.robotlab.robot.RobotRig
import com.makerspace.robotlab.robot.Vec3
import com.makerspace.robotlab.robot.lerpF
import com.makerspace.robotlab.robot.lerpV
import com.makerspace.robotlab.robot.smoothStep
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

enum class StudioTab(val title: String) {
    GALLERY("总览"),
    OBSERVE("观察"),
    MOTION("动作"),
    EXPLODE("拆解"),
    ASSEMBLY("装配挑战"),
    EXHIBIT("航天展区"),
}

data class MotionSnapshot(
    val time: Float = 0f,
    val angles: List<LegAngles> = Go2Kinematics.standPose().legs,
    val stance: List<Boolean> = List(4) { true },
    val phase: List<Float> = List(4) { 0f },
    val amplitude: Float = 0f,
    val baseHeight: Float = Go2Kinematics.STAND_HEIGHT,
    val footX: List<Float> = List(4) { 0f },
    val lift: List<Float> = List(4) { 0f },
)

private data class AttachAnim(
    val partId: String,
    val elapsed: Float = 0f,
    val duration: Float = 0.55f,
    val startPos: Vec3,
    val startQuat: com.makerspace.robotlab.robot.Quat4,
    val endPos: Vec3,
    val endQuat: com.makerspace.robotlab.robot.Quat4,
)

class StudioController(context: Context) {
    val assembly: RobotAssembly = try {
        val json = context.assets.open(Go2Catalog.ASSEMBLY_ASSET).bufferedReader().use { it.readText() }
        Go2Catalog.parse(json)
    } catch (t: Throwable) {
        Log.e(TAG, "assembly parse failed", t)
        error("无法读取模型元数据: ${t.message}")
    }

    val rig = RobotRig(assembly)
    var chosen by mutableStateOf(GalleryCatalog.spec("go2"))
        private set
    private val assets=context.assets
    var armDemo by mutableStateOf<com.makerspace.robotlab.gallery.ArmDemo?>(null)
        private set
    val wearing get() = armDemo?.active==true
    fun showArm(on:Boolean) {
        val demo=armDemo ?: return
        if(on) demo.start() else demo.stop()
        exhibitReset()
    }

    var gripper by mutableStateOf<com.makerspace.robotlab.gallery.Gripper?>(null)
        private set
    var engine by mutableStateOf<com.makerspace.robotlab.gallery.Engine?>(null)
        private set
    private val indexedLessons = lessons(context)
    val studyParts get() = indexedLessons[chosen.id].orEmpty()
    var studyPart by mutableStateOf<LessonPart?>(null)
        private set
    private var studyRoot:Entity? = null
    private var exhibitPitch = 0f
    private val initialPitch get() = when(chosen.id) { "gripper" -> 14f; "v8" -> 16f; else -> 0f }
    private var exhibitTicket = 0

    fun inspectStudyPart(id:String) {
        autoRotate=false
        if(wearing || tab!=StudioTab.EXHIBIT || exhibitState!="ready" || studyPart!=null) return
        val part=studyParts.firstOrNull { it.id==id } ?: return
        val source=exhibitRoot?.findEntity(id) ?: return
        try {
            val copy=part.copyVisuals(source)
            part.attachHit(copy)
            spatialContent?.addEntity(copy)
            studyRoot=copy
            studyPart=part
            exhibitRoot?.enabled=false
            exhibitReset()
            Log.i(TAG,"Inspecting ${chosen.id}/$id")
        } catch(t:Exception) {
            Log.e(TAG,"Cannot inspect $id",t)
            closeStudyPart()
        }
    }

    fun closeStudyPart() {
        autoRotate=false
        studyRoot?.let { destroyEntityTree(it) }
        studyRoot=null
        studyPart=null
        exhibitRoot?.enabled=true
        exhibitReset()
    }

    // Spatial entities can occlude Compose even when the menu is later in the tree.
    fun hideForRoom(hide:Boolean) {
        if(hide) autoRotate=false
        if(tab==StudioTab.EXHIBIT) exhibitRoot?.enabled=!hide
        else if(tab==StudioTab.OBSERVE) rig.setRobotVisible(!hide)
    }

    fun setDirectoryOpen(open: Boolean) {
        if(open) autoRotate=false
        if (tab == StudioTab.EXHIBIT) {
            if (studyParts.isNotEmpty()) exhibitRoot?.enabled = !open && studyRoot == null
        } else if (tab != StudioTab.GALLERY && !intro.active) {
            rig.setRobotVisible(!open && !isolatedOpen)
            rig.trayRoot?.enabled = !open
        }
    }

    fun tiltExhibit() {
        exhibitPitch=if(exhibitPitch>=60f) -30f else exhibitPitch+25f
        applyExhibitTransform()
    }
    fun openModel(id: String) {
        chosen = GalleryCatalog.spec(id)
        switchTab(if (id == "go2") StudioTab.OBSERVE else StudioTab.EXHIBIT)
    }


    // ---------------- preferences / brand launch policy
    private val prefs = context.getSharedPreferences("playcad_prefs", Context.MODE_PRIVATE)
    private var launchCount: Int = prefs.getInt("launch_count", 0)
    var skipIntroOnLaunch by mutableStateOf(prefs.getBoolean("skip_intro_on_launch", false))
        private set
    var muted by mutableStateOf(prefs.getBoolean("muted", false))
        private set
    var settingsOpen by mutableStateOf(false)
        private set
    var loadAttempt by mutableIntStateOf(0)
        private set
    private var debugOptions = IntroConfig.DebugOptions()
    val debugHideBackdrop: Boolean get() = debugOptions.hideBackdrop

    val intro: IntroController = IntroController(context, rig) { onIntroFinished() }

    // ---------------- global / UI state
    var tab by mutableStateOf(StudioTab.GALLERY)
        private set
    var loadState by mutableStateOf("loading") // loading | ready | error
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf("点击机器狗任意零件查看结构信息")
        private set
    var messageIsError by mutableStateOf(false)
        private set

    // ---------------- selection / inspector
    var selectedParts by mutableStateOf<Set<String>>(emptySet())
        private set
    var missingParts by mutableStateOf<List<String>>(emptyList())
        private set
    var isolatedOpen by mutableStateOf(false)
        private set
    var isolatedPartId by mutableStateOf<String?>(null)
        private set
    private var selectionOrder = ArrayList<String>()

    // ---------------- explode
    var explodeAmount by mutableFloatStateOf(0f)
        private set
    var explodeScope by mutableStateOf(ExplodeScope.ALL)
        private set

    // ---------------- motion
    var clip by mutableStateOf<MotionClip?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var loop by mutableStateOf(false)
        private set
    var forwardWalk by mutableStateOf(false)
        private set
    var manualMode by mutableStateOf(false)
        private set
    var manualLeg by mutableStateOf(LegId.FL)
        private set
    var manualAngles by mutableStateOf(LegAngles(0f, 0.95f, -1.9f))
        private set
    var motion by mutableStateOf(MotionSnapshot())
        private set

    // ---------------- challenge / assembly
    var challengeActive by mutableStateOf(false)
        private set
    var detachedParts by mutableStateOf<Set<String>>(emptySet())
        private set
    var challengeComplete by mutableStateOf(false)
        private set
    var celebrating by mutableStateOf(false)
        private set
    var challengeIntro by mutableStateOf(true)
    var history by mutableStateOf<List<List<String>>>(emptyList())
        private set

    private val redoStack = ArrayList<List<String>>()
    var canRedo by mutableStateOf(false)
        private set
    private val animQueue = ArrayList<String>()
    private var activeAnim: AttachAnim? = null
    private var isRedoSession = false
    private var challengePose: Go2Pose = Go2Kinematics.standPose()
    private var lastFrameNanos = 0L
    private var disposed = false

    private var spatialContent: SpatialViewContent? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ---------------- aerospace exhibit (local preview)
    var exhibitState by mutableStateOf("idle") // idle | loading | ready | error
        private set
    var exhibitError by mutableStateOf<String?>(null)
        private set
    var exhibitId by mutableStateOf<String?>(null)
        private set
    private var exhibitRoot: Entity? = null
    private var exhibitYaw = -35f
    private var exhibitScale = 0.17f


    private val challengeParts = listOf("FL_thigh", "FL_calf")
    private val traySlots = mapOf("FL_thigh" to 0, "FL_calf" to 1)

    init {
        val firstControllerInProcess = !PlayCADSession.processInitialized
        if (firstControllerInProcess) {
            launchCount = prefs.getInt("launch_count", 0) + 1
            prefs.edit().putInt("launch_count", launchCount).apply()
            PlayCADSession.processInitialized = true
        } else {
            launchCount = prefs.getInt("launch_count", 1)
        }
        val snapshot = PlayCADSession.introSnapshot
        val resumeInFlight = snapshot != null
        val workspaceAlreadyReached = PlayCADSession.workspaceReached
        val playOnLaunch = resumeInFlight || (!workspaceAlreadyReached && (launchCount == 1 || !skipIntroOnLaunch))
        intro.configureLaunch(playOnLaunch, muted, debugOptions)
        if (resumeInFlight) intro.configureResume(snapshot)
        Log.i(
            TAG,
            "launch=$launchCount newController=$firstControllerInProcess playIntro=$playOnLaunch " +
                "skipSetting=$skipIntroOnLaunch resumeInFlight=$resumeInFlight workspaceReached=$workspaceAlreadyReached",
        )
    }

    // ================================================================ binding

    fun bindRig(content: SpatialViewContent, loaded: Entity) {
        spatialContent = content
        try {
            val hadRobotBefore = intro.robotReady
            val wasIntroActive = intro.active
            rig.bind(content, loaded, Go2Kinematics.standPose())
            exhibitTicket++
            engine=null; gripper=null; armDemo=null
            studyRoot=null
            studyPart=null
            exhibitRoot = null
            challengePose = Go2Kinematics.standPose()
            loadState = "ready"
            motion = snapshotOf(challengePose, 0f)
            Log.i(TAG, "rig bound, parts=${assembly.parts.size} hadRobot=$hadRobotBefore introActive=$wasIntroActive")
            when {
                !hadRobotBefore -> intro.onRobotReady()
                wasIntroActive -> intro.onRobotRebound()
                else -> restoreWorkspaceAfterRebind()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "bindRig failed", t)
            loadState = "error"
            loadError = t.message ?: "模型绑定失败"
        }
    }

    /** Resume from background / recreated spatial window while already in the workspace. */
    private fun restoreWorkspaceAfterRebind() {
        playing = false
        clip = null
        manualMode = false
        celebrating = false
        exhibitId = null
        exhibitState = "idle"
        exhibitError = null
        challengeActive = false
        challengeComplete = false
        detachedParts = emptySet()
        missingParts = emptyList()
        selectedParts = emptySet()
        explodeAmount = 0f
        isolatedOpen = false
        isolatedPartId = null
        motion = snapshotOf(Go2Kinematics.standPose(), 0f)
        rig.setRobotVisible(tab != StudioTab.GALLERY && tab != StudioTab.EXHIBIT)
        rig.applySelection(emptySet())
        when (tab) {
            StudioTab.EXHIBIT -> loadExhibit(chosen.id)
            StudioTab.ASSEMBLY -> startChallenge()
            StudioTab.EXPLODE -> {
                rig.resetWrapperProjection(-38f,.67f,Vec3(-.02f,-.07f,0f))
                enterExplodeMode()
            }
            else -> Unit
        }
    }

    fun onLoadError(reason: String) {
        Log.e(TAG, "model load error: $reason")
        loadState = "error"
        loadError = reason
        postMessage("模型载入失败：$reason", error = true)
    }

    fun retryModelLoad() {
        if (rig.isLoaded) return
        loadState = "loading"
        loadError = null
        loadAttempt += 1
        Log.i(TAG, "retry model load attempt=$loadAttempt")
    }

    fun enterWorkspaceWithoutModel() {
        Log.w(TAG, "degraded entry to workspace without robot model")
        intro.degradeToWorkspace()
    }

    // ================================================================ brand / intro / settings

    fun applyDebugIntent(intent: Intent?) {
        if (intent == null) return
        val force = intent.getBooleanExtra("force_intro", false)
        val skip = intent.getBooleanExtra("skip_intro", false)
        val auto = intent.getBooleanExtra("auto_enter", false)
        val hold = intent.getFloatExtra("intro_hold", -1f)
        val transHold = intent.getFloatExtra("transition_hold", -1f)
        val hasDebug = force || skip || auto || hold >= 0f || transHold >= 0f
        if (!hasDebug) return
        debugOptions = IntroConfig.DebugOptions(
            forceReplay = force,
            skipIntro = skip,
            autoEnter = auto,
            holdSeconds = hold,
            transitionHold = transHold,
            hideBackdrop = intent.getBooleanExtra("hide_backdrop", false),
        )
        intro.applyDebugOptions(debugOptions)
        Log.i(TAG, "debug intent applied force=$force skip=$skip autoEnter=$auto hold=$hold transitionHold=$transHold")
    }

    /** Debug control through `adb shell settings put global playcad_intro_debug "hold=2.2,force=1"`. */
    fun applyDebugSetting(raw: String?) {
        if (raw.isNullOrBlank()) return
        val map = HashMap<String, String>()
        raw.split(',', ';').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) map[pair.substring(0, idx).trim()] = pair.substring(idx + 1).trim()
        }
        val opts = IntroConfig.DebugOptions(
            forceReplay = map["force"] == "1" || map["force"] == "true",
            skipIntro = map["skip"] == "1" || map["skip"] == "true",
            autoEnter = map["auto"] == "1" || map["auto"] == "true",
            holdSeconds = map["hold"]?.toFloatOrNull() ?: -1f,
            transitionHold = map["transition_hold"]?.toFloatOrNull() ?: -1f,
            hideBackdrop = map["nobg"] == "1" || map["nobg"] == "true",
        )
        map["startz"]?.toFloatOrNull()?.let { IntroConfig.START_Z = it }
        map["stopz"]?.toFloatOrNull()?.let { IntroConfig.STOP_Z = it }
        map["groundy"]?.toFloatOrNull()?.let { IntroConfig.GROUND_Y = it }
        map["scale"]?.toFloatOrNull()?.let { IntroConfig.ROBOT_SCALE = it }
        map["stride"]?.toFloatOrNull()?.let { IntroConfig.STRIDE_LENGTH = it }
        map["lift"]?.toFloatOrNull()?.let { IntroConfig.TROT_LIFT = it }
        map["bob"]?.toFloatOrNull()?.let { IntroConfig.BODY_BOB_AMPLITUDE = it }
        map["pitch"]?.toFloatOrNull()?.let { IntroConfig.BODY_PITCH_AMPLITUDE = it }
        debugOptions = opts
        intro.applyDebugOptions(opts)
        Log.i(TAG, "debug setting applied: $raw -> $opts startZ=${IntroConfig.START_Z} stopZ=${IntroConfig.STOP_Z} groundY=${IntroConfig.GROUND_Y} scale=${IntroConfig.ROBOT_SCALE} stride=${IntroConfig.STRIDE_LENGTH}")
    }

    fun openSettings() {
        settingsOpen = true
    }

    fun closeSettings() {
        settingsOpen = false
    }

    fun updateSkipIntroOnLaunch(value: Boolean) {
        skipIntroOnLaunch = value
        prefs.edit().putBoolean("skip_intro_on_launch", value).apply()
        Log.i(TAG, "skipIntroOnLaunch=$value")
    }

    fun updateMuted(value: Boolean) {
        muted = value
        prefs.edit().putBoolean("muted", value).apply()
        intro.setMuted(value)
        Log.i(TAG, "muted=$value")
    }

    fun replayIntro() {
        settingsOpen = false
        if (!rig.isLoaded) return
        resetWorkspaceForReplay()
        intro.startReplay()
        Log.i(TAG, "replaying intro")
    }

    fun onHostPause() {
        saveIntroSnapshotForResume()
        intro.setPaused(true)
    }

    private fun saveIntroSnapshotForResume() {
        if (!intro.active) return
        val snap = intro.captureSnapshot()
        if (snap != null) {
            PlayCADSession.introSnapshot = snap
        } else if (intro.state == IntroState.ENTER_WORKSPACE) {
            // Window torn down during the transition: resume directly in the workspace.
            PlayCADSession.workspaceReached = true
            PlayCADSession.introSnapshot = null
        }
    }

    fun onHostResume() {
        intro.setPaused(false)
        lastFrameNanos = 0L
    }

    private fun resetWorkspaceForReplay() {
        if (challengeActive) exitChallenge()
        if (rig.isExploding) {
            rig.exitExplode()
            explodeAmount = 0f
        }
        if (exhibitState != "idle" || exhibitId != null) unloadExhibit()
        playing = false
        clip = null
        manualMode = false
        loop = false
        forwardWalk = false
        celebrating = false
        challengeComplete = false
        clearSelection()
        closeIsolated()
        rig.setRobotVisible(true)
        rig.applySelection(emptySet())
        tab = StudioTab.GALLERY
    }

    private fun onIntroFinished() {
        // Intro either completed its transition or was skipped: land in the multi-model showroom.
        PlayCADSession.workspaceReached = true
        PlayCADSession.introSnapshot = null
        rig.applySelection(emptySet())
        challengePose = Go2Kinematics.standPose()
        motion = snapshotOf(challengePose, 0f)
        clip = null
        playing = false
        manualMode = false
        tab = StudioTab.GALLERY
        rig.setRobotVisible(false)
        postMessage("模型总览 · Go2 已就绪")
        Log.i(TAG, "intro finished -> multi-model gallery ready")
    }

    // ================================================================ frame loop

    fun onFrame(frameNanos: Long) {
        if (disposed) return
        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameNanos
            return
        }
        val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastFrameNanos = frameNanos
        if (intro.active) {
            intro.update(dt)
        } else if (rig.isLoaded) {
            if (studyPart==null && exhibitRoot?.enabled == true) { engine?.tick(dt)
                if(wearing) {
                    val demo=checkNotNull(armDemo)
                    demo.tick(dt)
                    applyExhibitTransform()
                } else gripper?.tick(dt) }
            if(autoRotate) rotateVisible(32f*dt,0f)
            advance(dt)
        }
    }

    private fun advance(dt: Float) {
        // 1) assembly animation has priority
        val anim = activeAnim
        if (anim != null) {
            val next = anim.copy(elapsed = anim.elapsed + dt)
            val k = smoothStep((next.elapsed / next.duration).coerceIn(0f, 1f))
            val pos = lerpV(next.startPos, next.endPos, k)
            val quat = com.makerspace.robotlab.robot.Quat4.slerp(next.startQuat, next.endQuat, k)
            rig.setPartLocal(anim.partId, pos, quat)
            if (next.elapsed >= next.duration) {
                rig.setPartLocal(anim.partId, anim.endPos, anim.endQuat)
                rig.markPartAttached(anim.partId)
                activeAnim = null
                startNextAttach()
            } else {
                activeAnim = next
            }
            return
        }

        // 2) motion clip playback
        val activeClip = clip
        if (playing && activeClip != null && !explodeActive()) {
            var t = motion.time + dt * speed
            if (t >= activeClip.duration) {
                if (loop) {
                    t %= activeClip.duration
                } else {
                    t = activeClip.duration
                    playing = false
                }
            }
            val pose = Go2Kinematics.poseFor(activeClip, t, forwardWalk && !celebrating)
            rig.applyPose(pose)
            motion = snapshotOf(pose, t)
        }
    }

    private fun explodeActive() = tab == StudioTab.EXPLODE

    private fun snapshotOf(pose: Go2Pose, time: Float): MotionSnapshot {
        val footX = ArrayList<Float>(4)
        val lift = ArrayList<Float>(4)
        val phase = pose.legPhase
        for (leg in LegId.values()) {
            val p = if (phase.size > leg.ordinal) phase[leg.ordinal] else 0f
            // reconstruct target from stance/swing only for readout (analytic, not from angles)
            val stance = pose.legStance.getOrElse(leg.ordinal) { true }
            val amp = pose.amplitude
            if (!stance && amp > 0.001f) {
                val u = ((p - Go2Kinematics.DUTY) / (1f - Go2Kinematics.DUTY)).coerceIn(0f, 1f)
                footX.add(amp * Go2Kinematics.STRIDE_ADVANCE * Go2Kinematics.DUTY * (-0.5f + smoothStep(u)))
                lift.add(amp * Go2Kinematics.LIFT_HEIGHT * kotlin.math.sin(Math.PI.toFloat() * u))
            } else {
                val u = (p / Go2Kinematics.DUTY).coerceIn(0f, 1f)
                footX.add(amp * Go2Kinematics.STRIDE_ADVANCE * Go2Kinematics.DUTY * (0.5f - u))
                lift.add(0f)
            }
        }
        return MotionSnapshot(
            time = time,
            angles = pose.legs,
            stance = pose.legStance,
            phase = pose.legPhase,
            amplitude = pose.amplitude,
            baseHeight = pose.baseHeight,
            footX = footX,
            lift = lift,
        )
    }

    // ================================================================ notifications

    fun postMessage(text: String, error: Boolean = false) {
        message = text
        messageIsError = error
        Log.i(TAG, "message[$error]: $text")
    }

    // ================================================================ tabs

    fun switchTab(newTab: StudioTab) {
        autoRotate=false
        if (newTab == tab) return
        rig.showSupport(null)
        closeIsolated()
        if (newTab != StudioTab.MOTION) playing = false
        when (tab) {
            StudioTab.ASSEMBLY -> exitChallenge()
            StudioTab.EXHIBIT -> unloadExhibit()
            StudioTab.EXPLODE -> {
                rig.applyExplode(0f, explodeScope)
                rig.exitExplode()
                explodeAmount = 0f
            }
            else -> {}
        }
        if (newTab == StudioTab.MOTION || newTab == StudioTab.EXPLODE || newTab == StudioTab.GALLERY) {
            if (selectedParts.isNotEmpty()) clearSelection()
        }
        tab = newTab
        rig.setRobotVisible(tab != StudioTab.GALLERY && tab != StudioTab.EXHIBIT)
        when (newTab) {
            StudioTab.GALLERY -> {
                pauseMotion()
                closeIsolated()
                resetManualPose()
                rig.resetView()
                postMessage("模型总览 · 点击卡片切换真实模型")
            }
            StudioTab.OBSERVE -> {
                if (selectedParts.isEmpty()) rig.resetView()
                postMessage("点击模型零件或列表查看信息；可旋转缩放观察")
            }
            StudioTab.MOTION -> {
                rig.resetWrapperProjection(-38f,.78f,Vec3(-.02f,.015f,0f))
                closeIsolated()
                postMessage("教学运动学演示 · 步态示意，非动力学仿真")
            }
            StudioTab.EXPLODE -> {
                rig.resetWrapperProjection(-38f,.67f,Vec3(-.02f,-.07f,0f))
                enterExplodeMode()
            }
            StudioTab.ASSEMBLY -> startChallenge()
            StudioTab.EXHIBIT -> {
                pauseMotion()
                closeIsolated()
                rig.setRobotVisible(false)
                loadExhibit(chosen.id)
            }
        }
    }

    // ================================================================ selection & inspector

    fun selectionOrderList(): List<String> {
        val ordered = selectionOrder.filter { it in selectedParts }
        return if (ordered.isNotEmpty()) ordered else selectedParts.toList()
    }

    fun onPartTapped(partId: String) {
        if (tab == StudioTab.MOTION) switchTab(StudioTab.OBSERVE)
        if (partId !in assembly.byId) return
        if (tab == StudioTab.GALLERY || tab == StudioTab.EXHIBIT) return
        if (tab == StudioTab.ASSEMBLY) {
            toggleMultiSelect(partId)
        } else {
            selectSingle(partId)
        }
    }

    private fun selectSingle(partId: String) {
        if (selectedParts.size == 1 && selectedParts.first() == partId) {
            selectedParts = emptySet()
            selectionOrder.clear()
            rig.applySelection(emptySet())
            if (isolatedOpen) closeIsolated()
            postMessage("已取消选择")
            return
        }
        selectionOrder.clear()
        selectionOrder.add(partId)
        selectedParts = setOf(partId)
        missingParts = emptyList()
        rig.applySelection(selectedParts)
        if (isolatedOpen) closeIsolated()
        val part = assembly.byId[partId]!!
        toggleIsolatedView()
        postMessage("已选中：${part.nameCn}")
    }

    private fun toggleMultiSelect(partId: String) {
        val next = LinkedHashSet(selectedParts)
        if (partId in next) {
            next.remove(partId)
            selectionOrder.remove(partId)
        } else {
            next.add(partId)
            selectionOrder.add(partId)
        }
        selectedParts = next
        missingParts = emptyList()
        rig.applySelection(selectedParts)
        postMessage("已选 ${next.size} 个零件")
    }

    fun clearSelection() {
        selectionOrder.clear()
        selectedParts = emptySet()
        missingParts = emptyList()
        rig.applySelection(emptySet())
        if (isolatedOpen) closeIsolated()
    }

    fun toggleIsolatedView() {
        autoRotate=false
        val id = selectedParts.firstOrNull() ?: return
        if (isolatedOpen && isolatedPartId == id) {
            closeIsolated()
        } else {
            val ok = rig.openIsolatedView(id, rig.currentPose())
            if (ok) {
                isolatedOpen = true
                isolatedPartId = id
                rig.setRobotVisible(false)
                val part = assembly.byId[id]!!
                postMessage("独立查看：${part.nameCn}（副本可自由旋转缩放）")
            } else {
                postMessage("独立查看副本创建失败", error = true)
            }
        }
    }

    fun closeIsolated() {
        autoRotate=false
        val wasOpen = isolatedOpen || rig.inspectionRoot != null
        if (wasOpen) {
            rig.closeIsolatedView()
        }
        isolatedOpen = false
        isolatedPartId = null
        if (wasOpen && !challengeActive) {
            rig.setRobotVisible(true)
            if(tab == StudioTab.EXPLODE) rig.resetWrapperProjection(-38f,.67f,Vec3(-.02f,-.07f,0f)) else rig.resetView()
        }
    }

    fun rotateIsolated(yaw: Float, pitch: Float = 0f) = rig.rotateIsolated(yaw, pitch)
    fun zoomIsolated(delta: Float) = rig.zoomIsolated(delta)
    fun resetIsolated() { autoRotate=false; rig.resetIsolated() }

    // ================================================================ view controls

    var autoRotate by mutableStateOf(false)

    fun rotateVisible(yaw: Float, pitch: Float) {
        when {
            isolatedOpen -> rotateIsolated(yaw,pitch)
            tab == StudioTab.EXHIBIT -> {
                exhibitPitch=(exhibitPitch+pitch).coerceIn(-89f,89f)
                exhibitOrbit(yaw)
            }
            tab != StudioTab.GALLERY && !challengeActive -> rig.orbitYaw(yaw,pitch)
        }
    }

    fun orbit(deltaDeg: Float) {
        if (challengeActive) return
        rig.orbitYaw(deltaDeg)
    }

    fun zoom(delta: Float) {
        if (challengeActive) return
        rig.setZoom(delta)
    }

    fun resetView() {
        autoRotate=false
        if (challengeActive) return
        rig.resetView()
        postMessage("视角已复位")
    }

    // ================================================================ motion

    fun playClip(newClip: MotionClip) {
        if (challengeActive || tab == StudioTab.EXPLODE) return
        closeIsolated()
        manualMode = false
        clip = newClip
        motion = snapshotOf(Go2Kinematics.poseFor(newClip, 0f, forwardWalk), 0f)
        playing = true
        val pose0 = Go2Kinematics.poseFor(newClip, 0f, forwardWalk && !celebrating)
        rig.applyPose(pose0)
        postMessage("播放：${newClip.title} · ${newClip.description}")
    }

    fun togglePlay() {
        if (challengeActive || tab == StudioTab.EXPLODE) return
        manualMode = false
        if (clip == null) {
            playClip(MotionClip.WALK)
            return
        }
        if (motion.time >= (clip?.duration ?: 0f)) {
            motion = snapshotOf(Go2Kinematics.poseFor(clip!!, 0f, forwardWalk), 0f)
        }
        playing = !playing
        postMessage(if (playing) "播放" else "已暂停")
    }

    fun pauseMotion() {
        if (playing) {
            playing = false
        }
    }

    fun changeSpeed(value: Float) {
        speed = value
        postMessage("播放速度 ${value}×")
    }

    fun toggleLoop() {
        loop = !loop
        postMessage(if (loop) "循环播放已开启" else "循环播放已关闭")
    }

    fun toggleForward() {
        forwardWalk = !forwardWalk
        val c = clip
        if (c != null && !playing && !manualMode && !challengeActive) {
            val pose = Go2Kinematics.poseFor(c, motion.time, forwardWalk && !celebrating)
            rig.applyPose(pose)
            motion = snapshotOf(pose, motion.time)
        }
        postMessage(if (forwardWalk) "行走模式：短距离前进" else "行走模式：原地观察")
    }

    fun seekTo(t: Float) {
        if (challengeActive || tab == StudioTab.EXPLODE) return
        val c = clip ?: return
        manualMode = false
        val clamped = t.coerceIn(0f, c.duration)
        val pose = Go2Kinematics.poseFor(c, clamped, forwardWalk && !celebrating)
        rig.applyPose(pose)
        motion = snapshotOf(pose, clamped)
    }

    fun stepBy(delta: Float) {
        if (challengeActive || tab == StudioTab.EXPLODE) return
        val c = clip ?: return
        playing = false
        manualMode = false
        val t = (motion.time + delta).coerceIn(0f, c.duration)
        val pose = Go2Kinematics.poseFor(c, t, forwardWalk && !celebrating)
        rig.applyPose(pose)
        motion = snapshotOf(pose, t)
        postMessage("单步：${"%.2f".format(t)}s")
    }

    fun selectManualLeg(leg: LegId) {
        manualLeg = leg
        val a = motion.angles.getOrElse(leg.ordinal) { Go2Kinematics.legIK(leg, Go2Kinematics.STAND_HEIGHT, 0f, 0f) }
        manualAngles = a
        postMessage("已选择 ${leg.nameCn}")
    }

    fun setManualJoint(which: Int, valueRad: Float) {
        if (challengeActive || tab == StudioTab.EXPLODE) return
        playing = false
        val wasManual = manualMode
        manualMode = true
        clip = null
        val cur = if (wasManual) {
            manualAngles
        } else {
            motion.angles.getOrElse(manualLeg.ordinal) { manualAngles }
        }
        val updated = when (which) {
            0 -> cur.copy(hipRad = valueRad.coerceIn(-Go2Kinematics.HIP_LIMIT, Go2Kinematics.HIP_LIMIT))
            1 -> {
                val (mn, mx) = if (manualLeg == LegId.FL || manualLeg == LegId.FR) {
                    Go2Kinematics.FRONT_THIGH_MIN to Go2Kinematics.FRONT_THIGH_MAX
                } else {
                    Go2Kinematics.BACK_THIGH_MIN to Go2Kinematics.BACK_THIGH_MAX
                }
                cur.copy(thighRad = valueRad.coerceIn(mn, mx))
            }
            else -> cur.copy(calfRad = valueRad.coerceIn(Go2Kinematics.CALF_MIN, Go2Kinematics.CALF_MAX))
        }
        manualAngles = updated
        applyManualPose()
    }

    fun adjustManualJoint(which: Int, deltaRad: Float) {
        if (challengeActive || tab == StudioTab.EXPLODE) return
        val base = if (manualMode) {
            manualAngles
        } else {
            motion.angles.getOrElse(manualLeg.ordinal) { manualAngles }
        }
        val value = when (which) {
            0 -> base.hipRad
            1 -> base.thighRad
            else -> base.calfRad
        } + deltaRad
        setManualJoint(which, value)
    }

    private fun applyManualPose() {
        val baseLegs = Go2Kinematics.standPose().legs.toMutableList()
        baseLegs[manualLeg.ordinal] = manualAngles
        val pose = Go2Pose(
            baseHeight = Go2Kinematics.STAND_HEIGHT,
            bodyX = 0f,
            bodyLateralZ = 0f,
            legs = baseLegs,
        )
        rig.applyPose(pose)
        motion = snapshotOf(pose, 0f)
    }

    fun resetManualPose() {
        manualMode = false
        playing = false
        clip = null
        manualAngles = Go2Kinematics.legIK(manualLeg, Go2Kinematics.STAND_HEIGHT, 0f, 0f)
        val pose = Go2Kinematics.standPose()
        rig.applyPose(pose)
        motion = snapshotOf(pose, 0f)
        postMessage("已回到站姿")
    }

    // ================================================================ explode

    private fun enterExplodeMode() {
        if (challengeActive) exitChallenge()
        // freeze the current pose
        if (clip == null || manualMode) {
            // use current rig pose (stand / manual)
        }
        val frozen = rig.currentPose()
        playing = false
        closeIsolated()
        rig.enterExplode(frozen)
        explodeScope = ExplodeScope.ALL
        explodeAmount = 0f
        rig.applyExplode(0f, explodeScope)
        postMessage("拆解模式：拖动滑杆或点击快捷按钮展开零件")
    }

    fun updateExplodeAmount(value: Float) {
        if (!rig.isExploding) return
        val v = value.coerceIn(0f, 1f)
        explodeAmount = v
        rig.applyExplode(v, explodeScope)
    }

    fun updateExplodeScope(scope: ExplodeScope) {
        if (!rig.isExploding) return
        explodeScope = scope
        rig.applyExplode(explodeAmount, scope)
    }

    fun presetExplode(scope: ExplodeScope) {
        if (tab != StudioTab.EXPLODE) return
        explodeScope = scope
        explodeAmount = 1f
        rig.applyExplode(1f, scope)
        postMessage(if (scope == ExplodeScope.ALL) "整机展开 100%" else "左前腿展开 100%")
    }

    fun restoreExplode() {
        if (!rig.isExploding) {
            explodeAmount = 0f
            return
        }
        explodeAmount = 0f
        rig.applyExplode(0f, explodeScope)
        postMessage("已复原到基准装配姿态")
    }

    // ================================================================ challenge

    fun startChallenge() {
        // Called when entering ASSEMBLY tab.
        if (challengeActive) return
        closeIsolated()
        if (tab == StudioTab.EXPLODE) rig.exitExplode()
        playing = false
        manualMode = false
        clip = null
        explodeAmount = 0f
        challengePose = Go2Kinematics.standPose()
        rig.resetWrapperProjection(-105f, 0.80f * RobotRig.SPACE_ZOOM, Vec3(0.07f, -0.12f, 0f) * RobotRig.SPACE_ZOOM)
        rig.applyPose(challengePose)
        motion = snapshotOf(challengePose, 0f)
        selectionOrder.clear()
        selectedParts = emptySet()
        missingParts = emptyList()
        history = emptyList()
        redoStack.clear()
        canRedo = false
        challengeComplete = false
        celebrating = false
        activeAnim = null
        animQueue.clear()
        rig.clearChallengeBaselines()
        rig.ensureTray()
        rig.detachPart("FL_thigh", traySlots["FL_thigh"] ?: 0)
        rig.detachPart("FL_calf", traySlots["FL_calf"] ?: 1)
        detachedParts = setOf("FL_thigh", "FL_calf")
        challengeActive = true
        challengeIntro = true
        Log.i(TAG, "challenge started detached=$detachedParts")
        postMessage("挑战：让机器狗重新迈步 — 左前腿缺少大腿与小腿，请选对零件试拼")
    }

    fun attemptAssemble() {
        if (!challengeActive) return
        if (activeAnim != null) {
            postMessage("正在拼装中，请稍候…")
            return
        }
        val selected = selectionOrder.filter { it in selectedParts }.ifEmpty { selectedParts.toList() }
        val attached = assembly.parts.map { it.id }.filter { it !in detachedParts }.toSet()
        when (val result = assembly.validateMount(selected, detachedParts, attached)) {
            is MountValidation.Invalid -> {
                missingParts = result.missing ?: emptyList()
                rig.applySelection(selectedParts)
                if (missingParts.isNotEmpty()) rig.applyMissingHighlight(missingParts)
                postMessage(result.reason, error = true)
                Log.i(TAG, "mount rejected: ${result.reason} selected=$selected")
            }
            is MountValidation.Valid -> {
                missingParts = emptyList()
                rig.applySelection(selectedParts)
                isRedoSession = false
                pendingStepParts = ArrayList(result.ordered)
                animQueue.clear()
                animQueue.addAll(result.ordered)
                val names = result.ordered.joinToString("、") { assembly.byId[it]?.nameCn ?: it }
                postMessage("开始试拼：$names")
                startNextAttach()
            }
        }
    }

    private fun startNextAttach() {
        if (animQueue.isEmpty()) {
            finishAssembleStep()
            return
        }
        val partId = animQueue.removeAt(0)
        val endLocal = rig.baselineLocal(partId)
        val trayMatrix = rig.trayPlacementContentMatrix(partId)
        if (endLocal == null || trayMatrix == null) {
            postMessage("拼装定位失败：$partId", error = true)
            animQueue.clear()
            selectionOrder.clear()
            selectedParts = emptySet()
            return
        }
        val parentId = assembly.byId[partId]?.parent
        val wrapperM = rig.wrapperContentMatrix()
        val frozen = rig.frozenWorldMatrices(challengePose)
        val parentRoot = parentId?.let { frozen[it] } ?: com.makerspace.robotlab.robot.Mat4.identity()
        val parentContent = com.makerspace.robotlab.robot.Mat4.multiply(wrapperM, parentRoot)
        val startLocalM = com.makerspace.robotlab.robot.Mat4.multiply(
            com.makerspace.robotlab.robot.Mat4.invertRigid(parentContent),
            trayMatrix,
        )
        val startPos = startLocalM.translation()
        val startQuat = com.makerspace.robotlab.robot.Quat4.fromMatrix(startLocalM)
        rig.reparentToOriginal(partId)
        rig.setPartLocal(partId, startPos, startQuat)
        activeAnim = AttachAnim(
            partId = partId,
            startPos = startPos,
            startQuat = startQuat,
            endPos = endLocal.first,
            endQuat = endLocal.second,
        )
        Log.i(TAG, "attach anim start $partId start=$startPos end=${endLocal.first}")
    }

    private fun finishAssembleStep() {
        if (isRedoSession) {
            isRedoSession = false
        }
        // Determine which parts were just attached: everything not detached that belongs to challenge chain
        // We rely on selection that was submitted. Recompute: attached parts from selected at start.
        // Simpler: track via pendingStepParts set in attemptAssemble / redo.
        val step = pendingStepParts.toList()
        pendingStepParts.clear()
        if (step.isEmpty()) return
        val newDetached = detachedParts - step.toSet()
        detachedParts = newDetached
        history = history + listOf(step)
        if (!isRedoPush) {
            redoStack.clear()
            canRedo = false
        }
        isRedoPush = false
        selectionOrder.clear()
        selectedParts = emptySet()
        missingParts = emptyList()
        rig.applySelection(emptySet())
        val names = step.joinToString("、") { assembly.byId[it]?.nameCn ?: it }
        val err = rig.verifyBaselineError(challengePose)
        Log.i(TAG, "attached step=$step detached=$detachedParts baselineError=$err")
        if (newDetached.isEmpty()) {
            completeChallenge()
        } else {
            val remain = newDetached.joinToString("、") { assembly.byId[it]?.nameCn ?: it }
            postMessage("已拼装：$names。还缺少：$remain")
        }
    }

    private var pendingStepParts = ArrayList<String>()
    private var isRedoPush = false

    private fun completeChallenge() {
        challengeComplete = true
        challengeIntro = false
        val err = rig.verifyBaselineError(challengePose, tolerance = 0.5f)
        Log.i(TAG, "challenge complete, baseline position error=${err}m")
        postMessage("挑战完成！左前腿已归位，机器狗重新迈步庆祝")
        // celebration: greet (crouch + walk)
        celebrating = true
        clip = MotionClip.GREET
        playing = true
        forwardWalk = false
        loop = false
        motion = snapshotOf(Go2Kinematics.poseFor(MotionClip.GREET, 0f, false), 0f)
        rig.applyPose(Go2Kinematics.poseFor(MotionClip.GREET, 0f, false))
    }

    fun undoAssembly() {
        if (!challengeActive || activeAnim != null) return
        if (history.isEmpty()) {
            postMessage("没有可撤销的拼装步骤")
            return
        }
        stopCelebration()
        val step = history.last()
        history = history.dropLast(1)
        redoStack.add(step)
        canRedo = true
        for (partId in step.reversed()) {
            rig.detachPart(partId, traySlots[partId] ?: 0)
            detachedParts = detachedParts + partId
        }
        challengeComplete = false
        selectionOrder.clear()
        selectionOrder.addAll(step)
        selectedParts = step.toSet()
        rig.applySelection(selectedParts)
        val names = step.joinToString("、") { assembly.byId[it]?.nameCn ?: it }
        postMessage("已撤销：$names 回到零件托盘")
    }

    fun redoAssembly() {
        if (!challengeActive || activeAnim != null) return
        val step = redoStack.removeAt(redoStack.lastIndex)
        canRedo = redoStack.isNotEmpty()
        stopCelebration()
        challengeComplete = false
        isRedoSession = true
        isRedoPush = true
        pendingStepParts = ArrayList(step)
        animQueue.clear()
        animQueue.addAll(step)
        postMessage("重做拼装：${step.joinToString("、") { assembly.byId[it]?.nameCn ?: it }}")
        // start mount validation path manually
        selectionOrder.clear()
        selectedParts = step.toSet()
        startNextAttach()
    }

    fun disbandAssembly() {
        if (!challengeActive || activeAnim != null) return
        stopCelebration()
        val allOnBody = history.flatten().reversed()
        for (partId in allOnBody) {
            rig.detachPart(partId, traySlots[partId] ?: 0)
        }
        detachedParts = setOf("FL_thigh", "FL_calf")
        // ensure both are in detached (if not previously attached they remain in tray)
        history = emptyList()
        redoStack.clear()
        canRedo = false
        challengeComplete = false
        selectionOrder.clear()
        selectedParts = emptySet()
        missingParts = emptyList()
        rig.applySelection(emptySet())
        rig.applyPose(challengePose)
        postMessage("已解散拼装，零件回到托盘")
    }

    fun restartChallenge() {
        if (activeAnim != null) return
        // restore everything then rebuild challenge state
        stopCelebration()
        for (partId in challengeParts) {
            rig.restoreBaselineLocal(partId)
        }
        challengeActive = false
        history = emptyList()
        redoStack.clear()
        canRedo = false
        detachedParts = emptySet()
        selectionOrder.clear()
        selectedParts = emptySet()
        rig.applySelection(emptySet())
        decideTabStartChallenge()
    }

    private fun decideTabStartChallenge() {
        // setTab(ASSEMBLY) will call startChallenge(); directly invoke the setup
        if (tab == StudioTab.ASSEMBLY) {
            startChallenge()
        }
    }

    private fun stopCelebration() {
        if (celebrating) {
            celebrating = false
            playing = false
            clip = null
            rig.applyPose(challengePose)
            motion = snapshotOf(challengePose, 0f)
        }
    }

    private fun exitChallenge() {
        if (!challengeActive) return
        stopCelebration()
        activeAnim = null
        animQueue.clear()
        pendingStepParts.clear()
        for (partId in challengeParts) {
            rig.restoreBaselineLocal(partId)
        }
        rig.clearChallengeBaselines()
        rig.destroyTray()
        challengeActive = false
        challengeComplete = false
        detachedParts = emptySet()
        history = emptyList()
        redoStack.clear()
        canRedo = false
        selectionOrder.clear()
        selectedParts = emptySet()
        missingParts = emptyList()
        rig.applySelection(emptySet())
        rig.applyPose(Go2Kinematics.standPose())
        motion = snapshotOf(Go2Kinematics.standPose(), 0f)
        rig.resetView()
        Log.i(TAG, "challenge exited, parts restored")
    }

    // ---------------------------------------------------------------- forwarded pending step tracking

    /** Must be set before mounting animations begin so finishAssembleStep knows what was attached. */
    fun setPendingStep(parts: List<String>) {
        pendingStepParts = ArrayList(parts)
    }

    // ================================================================ aerospace exhibit

    fun loadExhibit(id: String) {
        val spec = GalleryCatalog.spec(id)
        if (tab != StudioTab.EXHIBIT || id != chosen.id) return
        if (exhibitState == "loading" || exhibitState == "ready") return
        val ticket = ++exhibitTicket
        exhibitId = id
        exhibitState = "loading"
        exhibitError = null
        postMessage("正在载入${spec.title}…")
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    Entity.load("asset://${spec.asset}")
                }
                if (tab != StudioTab.EXHIBIT || exhibitId != id || ticket != exhibitTicket) {
                    try { loaded.destroy() } catch (_: Throwable) {}
                    return@launch
                }
                if(id=="gripper") gripper=com.makerspace.robotlab.gallery.Gripper(loaded)
                if(id=="v8") engine=com.makerspace.robotlab.gallery.Engine(assets,loaded)
                val root = Entity()
                root.setName("exhibit_root")
                root.components.set(TransformComponent())
                if(id=="gripper") {
                    val mount=Entity()
                    mount.components.set(TransformComponent())
                    mount.addChild(loaded)
                    root.addChild(mount)
                    val arm=withContext(Dispatchers.IO) { Entity.load("asset://models/arm.glb") }
                    root.addChild(arm)
                    if(ticket!=exhibitTicket || tab!=StudioTab.EXHIBIT) {
                        destroyEntityTree(root)
                        return@launch
                    }
                    armDemo=com.makerspace.robotlab.gallery.ArmDemo(arm,mount,checkNotNull(gripper))
                } else root.addChild(loaded)
                if(studyParts.isEmpty()) spec.attachHandle(root)
                spatialContent?.addEntity(root)
                exhibitRoot = root
                for(part in studyParts) {
                    loaded.findEntity(part.id)?.let { node ->
                        runCatching { part.attachHit(node) }.onFailure { Log.w(TAG,"Hitbox ${part.id}",it) }
                    }
                }
                exhibitPitch = initialPitch
                exhibitYaw = spec.yaw
                exhibitScale = spec.scale
                applyExhibitTransform()
                exhibitState = "ready"
                Log.i(TAG, "exhibit loaded: $id")
                postMessage("${spec.title} · 外观观察")
            } catch (t: Throwable) {
                if (ticket != exhibitTicket) return@launch
                Log.e(TAG, "exhibit load failed", t)
                exhibitState = "error"
                exhibitError = t.message ?: "载入失败"
                postMessage("模型载入失败：${t.message}", error = true)
            }
        }
    }

    private fun destroyEntityTree(entity: Entity) {
        val kids = entity.getChildren()
        if (kids != null) {
            for (child in kids) {
                destroyEntityTree(child)
            }
        }
        entity.removeFromParent()
        try {
            if (entity.valid) entity.destroy()
        } catch (_: Throwable) {
        }
    }

    private fun unloadExhibit() {
        exhibitTicket++
        engine=null; gripper=null; armDemo=null
        if(studyRoot!=null) closeStudyPart()
        val root = exhibitRoot
        exhibitRoot = null
        if (root != null) {
            try {
                destroyEntityTree(root)
            } catch (_: Throwable) {
            }
        }
        exhibitState = "idle"
        exhibitId = null
        exhibitError = null
        rig.setRobotVisible(true)
        Log.i(TAG, "exhibit released")
    }

    private fun applyExhibitTransform() {
        val root = studyRoot ?: exhibitRoot ?: return
        val tc = root.components[TransformComponent::class.java] ?: return
        val q = com.makerspace.robotlab.robot.Quat4.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(exhibitYaw.toDouble()).toFloat())
        val pitch = com.makerspace.robotlab.robot.Quat4.fromAxisAngle(Vec3(1f,0f,0f),Math.toRadians(exhibitPitch.toDouble()).toFloat())
        val view=pitch*q
        val demo=armDemo?.takeIf { it.active }
        val rotation=if(demo!=null) view*demo.rotation else view
        val shift=if(demo!=null) view.rotate((demo.wrist+Vec3(.04f,-.065f,.36f))*exhibitScale)
            else view.rotate((studyPart?.center ?: chosen.center)*(-exhibitScale))
        tc.position = Vector3(shift.x, .035f+shift.y, shift.z)
        tc.quaternion = Quat(rotation.x, rotation.y, rotation.z, rotation.w)
        tc.scaleVector = Vector3(exhibitScale, exhibitScale, exhibitScale)
    }

    fun exhibitOrbit(deltaDeg: Float) {
        exhibitYaw += deltaDeg
        applyExhibitTransform()
    }

    fun exhibitZoom(delta: Float) {
        val fit=if(wearing) .94f else studyPart?.scale ?: chosen.scale
        exhibitScale = (exhibitScale + delta * fit).coerceIn(fit * .45f, fit * 1.65f)
        applyExhibitTransform()
    }

    fun exhibitReset() {
        autoRotate=false
        exhibitYaw = if(wearing) 78f else chosen.yaw
        exhibitPitch=if(wearing) -9f else initialPitch
        exhibitScale = if(wearing) .94f else studyPart?.scale ?: chosen.scale
        applyExhibitTransform()
        postMessage("展品视角已复位")
    }

    // ================================================================ lifecycle

    fun dispose() {
        saveIntroSnapshotForResume()
        disposed = true
        try {
            intro.onDispose()
            unloadExhibit()
            rig.closeIsolatedView()
            rig.destroyTray()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TAG = "MakerSpaceStudio"
    }
}
