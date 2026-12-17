package com.makerspace.robotlab.robot

import android.util.Log
import com.makerspace.robotlab.data.PartSpec
import com.makerspace.robotlab.data.RobotAssembly
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.max

enum class ExplodeScope { ALL, FRONT_LEFT }

/**
 * Owns the live ECS entities for the Go2 assembly. UI/logic layers only talk to this rig.
 * All methods must be called on the main thread.
 */
class RobotRig(val assembly: RobotAssembly) {
    var content: SpatialViewContent? = null
        private set

    lateinit var wrapper: Entity
        private set
    lateinit var loaded: Entity
        private set

    private val bodyNodes = HashMap<String, Entity>()
    private val meshNodes = HashMap<String, List<Entity>>()
    private val markers = HashMap<String, UnlitMaterial>()
    private var supportActive = false

    /** Contact phase, not a measured load. Colour follows the actual gait snapshot. */
    fun showSupport(stance: List<Boolean>?) {
        if (!supportActive && stance == null) return
        supportActive = stance != null
        for (leg in LegId.values()) {
            val grounded = stance?.getOrNull(leg.ordinal) ?: true
            val tint = when {
                stance == null -> Color4(1f,.42f,.1f,1f)
                grounded -> Color4(1f,.28f,.03f,1f)
                else -> Color4(.02f,.65f,1f,1f)
            }
            for (segment in listOf("hip","thigh","calf")) {
                val id = "${leg.code}_$segment"
                markers[id]?.setBaseColor(tint)
                markers[id]?.setOpacity(if (supportActive) .42f else .22f)
                highlightBoxes[id]?.enabled = supportActive
            }
        }
    }

    private val highlightBoxes = HashMap<String, Entity>()
    private val hitboxes = HashMap<String, Entity>()

    private var wrapperOffset = WORKSPACE_OFFSET
    private var wrapperPitchDeg = 0f
    private var wrapperYawDeg = WORKSPACE_YAW
    private var wrapperScale = WORKSPACE_SCALE

    // Explode baseline (root frame, frozen when entering explode mode)
    private var explodeBaseline: Map<String, Mat4> = emptyMap()
    private var explodeActive = false
    private var lastPose: Go2Pose = Go2Kinematics.standPose()

    // Challenge / tray state
    var trayRoot: Entity? = null
        private set
    private val trayPlacements = HashMap<String, Pair<Vec3, Quat4>>()
    private val challengeBaselineLocal = HashMap<String, Pair<Vec3, Quat4>>()

    var isLoaded = false
        private set

    val wrapperYaw: Float get() = wrapperYawDeg
    val wrapperScaleValue: Float get() = wrapperScale

    fun bind(content: SpatialViewContent, loadedEntity: Entity, pose: Go2Pose) {
        this.content = content
        this.loaded = loadedEntity
        wrapper = Entity()
        wrapper.setName("robot_root")
        wrapper.components.set(TransformComponent())
        loaded.setName("go2_model")
        wrapper.addChild(loaded)
        content.addEntity(wrapper)

        val missing = ArrayList<String>()
        for (part in assembly.parts) {
            val node = loaded.findEntity(part.id)
            if (node == null) {
                missing.add(part.id)
                continue
            }
            bodyNodes[part.id] = node
            node.setName(part.id)
            createHitboxAndHighlight(part, node)
            val meshes = node.getChildren().filter { it.components[ModelComponent::class.java] != null }
            meshNodes[part.id] = meshes
        }
        Log.i(TAG, "bind: parts=${assembly.parts.size} missing=$missing wrapperChildren=${loaded.getChildren().size}")
        dumpHierarchy(loaded, 0)
        isLoaded = true
        applyWrapper(0f)
        applyPose(pose)
    }

    private fun dumpHierarchy(e: Entity, depth: Int) {
        if (depth > 3) return
        val name = e.getName()
        val tc = e.components[TransformComponent::class.java]
        Log.d(TAG, "  ".repeat(depth) + "$name pos=${tc?.position} rot=${tc?.quaternion}")
        e.getChildren().forEach { dumpHierarchy(it, depth + 1) }
    }

    private fun createHitboxAndHighlight(part: PartSpec, node: Entity) {
        val center = part.bboxCenter
        val size = part.bboxSize
        val paddedSize = Vec3(
            max(size.x * 1.06f, 0.03f),
            max(size.y * 1.06f, 0.03f),
            max(size.z * 1.06f, 0.03f),
        )
        try {
            val shape = ShapeResource.createBox(Vector3(paddedSize.x, paddedSize.y, paddedSize.z))
            val phys = PhysicsMaterialResource()
            val hit = Entity()
            hit.setName("hit_${part.id}")
            hit.components.set(
                TransformComponent(Vector3(center.x, center.y, center.z), Quat(), Vector3(1f, 1f, 1f))
            )
            hit.components.set(InteractableComponent())
            hit.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = phys))
            hit.components.set(HoverEffectComponent())
            node.addChild(hit)
            hitboxes[part.id] = hit
        } catch (t: Throwable) {
            Log.w(TAG, "hitbox failed for ${part.id}: ${t.message}")
        }
        try {
            val mesh = MeshResource.createBox(Vector3(paddedSize.x, paddedSize.y, paddedSize.z), 0f)
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT)
            mat.setBaseColor(Color4(1f, 0.42f, 0.10f, 1f))
            mat.setOpacity(0.22f)
            markers[part.id] = mat
            val hl = Entity()
            hl.setName("hl_${part.id}")
            hl.components.set(
                TransformComponent(Vector3(center.x, center.y, center.z), Quat(), Vector3(1f, 1f, 1f))
            )
            hl.components.set(ModelComponent(mesh, mat))
            hl.enabled = false
            node.addChild(hl)
            highlightBoxes[part.id] = hl
        } catch (t: Throwable) {
            Log.w(TAG, "highlight box failed for ${part.id}: ${t.message}")
        }
    }

    fun setRobotVisible(visible: Boolean) {
        if (isLoaded) wrapper.enabled = visible
    }

    fun partFromHitName(name: String?): String? {
        if (name == null || !name.startsWith("hit_")) return null
        val id = name.removePrefix("hit_")
        return if (assembly.byId.containsKey(id)) id else null
    }

    fun applyWrapper(bodyX: Float, extraOffset: Vec3 = Vec3(0f, 0f, 0f)) {
        if (!isLoaded) return
        val tc = wrapper.components[TransformComponent::class.java] ?: return
        val yawRad = Math.toRadians(wrapperYawDeg.toDouble()).toFloat()
        val pitch = Quat4.fromAxisAngle(Vec3(1f,0f,0f), Math.toRadians(wrapperPitchDeg.toDouble()).toFloat())
        val q = pitch * Quat4.fromAxisAngle(Vec3(0f, 1f, 0f), yawRad)
        val center = Vec3(0f, .19f * wrapperScale, 0f)
        val pivot = center - pitch.rotate(center)
        tc.position = Vector3(
            wrapperOffset.x + extraOffset.x + bodyX * wrapperScale,
            wrapperOffset.y + extraOffset.y + pivot.y,
            wrapperOffset.z + extraOffset.z + pivot.z,
        )
        tc.quaternion = Quat(q.x, q.y, q.z, q.w)
        tc.scaleVector = Vector3(wrapperScale, wrapperScale, wrapperScale)
    }

    fun orbitYaw(deltaDeg: Float, pitch:Float=0f) {
        wrapperPitchDeg=(wrapperPitchDeg+pitch).coerceIn(-89f,89f)
        wrapperYawDeg = (wrapperYawDeg + deltaDeg)
        applyWrapper(lastPose.bodyX)
    }

    fun setYaw(yawDeg: Float) {
        wrapperPitchDeg = 0f
        wrapperYawDeg = yawDeg
        applyWrapper(lastPose.bodyX)
    }

    fun setZoom(delta: Float) {
        wrapperScale = (wrapperScale + delta).coerceIn(0.65f, 1.85f)
        applyWrapper(lastPose.bodyX)
    }

    fun resetView() {
        wrapperOffset = WORKSPACE_OFFSET
        wrapperPitchDeg = 0f
        wrapperYawDeg = WORKSPACE_YAW
        wrapperScale = WORKSPACE_SCALE
        applyWrapper(lastPose.bodyX)
    }

    /** Directly place the robot wrapper in SpatialView content space (intro / transition). */
    fun applyIntroTransform(offset: Vec3, yawDeg: Float, scale: Float, pose: Go2Pose) {
        wrapperOffset = offset
        wrapperPitchDeg = 0f
        wrapperYawDeg = yawDeg
        wrapperScale = scale
        applyPose(pose)
    }

    /** Fade the real mesh materials without touching the persisted workspace opacity state. */
    fun setModelOpacity(opacity: Float) {
        if (!isLoaded) return
        val v = opacity.coerceIn(0f, 1f)
        for (part in assembly.parts) {
            for (meshNode in meshNodes[part.id].orEmpty()) {
                val comp = meshNode.components[OpacityControllerComponent::class.java]
                    ?: OpacityControllerComponent(1f).also { meshNode.components.set(it) }
                comp.opacity = v
            }
        }
    }

    fun resetWrapperProjection(yawDeg: Float, scale: Float, offset: Vec3) {
        wrapperPitchDeg = 0f
        wrapperYawDeg = yawDeg
        wrapperScale = scale
        wrapperOffset = offset
        applyWrapper(lastPose.bodyX)
    }

    private fun jointQuat(partId: String, pose: Go2Pose): Quat4 {
        if (!partId.contains("_")) return Quat4.IDENTITY
        val prefix = partId.substringBefore("_")
        val suffix = partId.substringAfter("_")
        val leg = try {
            LegId.ofPrefix(prefix)
        } catch (e: Exception) {
            return Quat4.IDENTITY
        }
        val a = pose.leg(leg)
        return when (suffix) {
            "hip" -> Quat4.fromAxisAngle(Vec3(1f, 0f, 0f), a.hipRad)
            "thigh" -> Quat4.fromAxisAngle(Vec3(0f, 0f, -1f), a.thighRad)
            "calf" -> Quat4.fromAxisAngle(Vec3(0f, 0f, -1f), a.calfRad)
            else -> Quat4.IDENTITY
        }
    }

    private fun setNodeLocal(partId: String, pos: Vec3, quat: Quat4) {
        val node = bodyNodes[partId] ?: return
        val tc = node.components[TransformComponent::class.java] ?: return
        tc.position = Vector3(pos.x, pos.y, pos.z)
        val q = quat.normalized()
        tc.quaternion = Quat(q.x, q.y, q.z, q.w)
    }

    /** Apply the kinematic pose (joint angles + base height + base position) to the imported hierarchy. */
    fun applyPose(pose: Go2Pose) {
        lastPose = pose
        if (!isLoaded) return
        applyWrapper(pose.bodyX)
        if (explodeActive) return
        for (part in assembly.parts) {
            if (part.id == "base") {
                val baseQuat = if (pose.bodyPitchRad != 0f) {
                    part.localQuat * Quat4.fromAxisAngle(Vec3(0f, 0f, 1f), pose.bodyPitchRad)
                } else {
                    part.localQuat
                }
                setNodeLocal(part.id, Vec3(0f, pose.baseHeight, pose.bodyLateralZ), baseQuat)
            } else {
                val q = part.localQuat * jointQuat(part.id, pose)
                setNodeLocal(part.id, part.localPos, q)
            }
        }
    }

    fun currentPose(): Go2Pose = lastPose

    // ---------------------------------------------------------------- selection / highlight

    fun applySelection(selected: Set<String>) {
        if (!isLoaded) return
        val focus = selected.isNotEmpty()
        for (part in assembly.parts) {
            val meshes = meshNodes[part.id].orEmpty()
            val op = if (!focus || part.id in selected) 1f else 0.28f
            for (meshNode in meshes) {
                val comp = meshNode.components[OpacityControllerComponent::class.java]
                    ?: OpacityControllerComponent(1f).also { meshNode.components.set(it) }
                comp.opacity = op
            }
            highlightBoxes[part.id]?.enabled = focus && (part.id in selected)
        }
    }

    fun applyMissingHighlight(missing: List<String>) {
        if (!isLoaded) return
        // Highlight missing parts with their orange box while keeping selection untouched.
        for (part in assembly.parts) {
            val box = highlightBoxes[part.id] ?: continue
            if (part.id in missing) box.enabled = true
        }
    }

    // ---------------------------------------------------------------- explode

    private fun computeWorldMatrices(pose: Go2Pose): Map<String, Mat4> {
        val result = HashMap<String, Mat4>()
        result["__root__"] = Mat4.identity()
        // Parents always appear before children in assembly.parts (MuJoCo body order).
        for (part in assembly.parts) {
            val parentKey = part.parent ?: "__root__"
            val parentM = result[parentKey] ?: Mat4.identity()
            val local: Mat4
            if (part.id == "base") {
                val baseQuat = if (pose.bodyPitchRad != 0f) {
                    part.localQuat * Quat4.fromAxisAngle(Vec3(0f, 0f, 1f), pose.bodyPitchRad)
                } else {
                    part.localQuat
                }
                local = Mat4.fromPosQuat(Vec3(0f, pose.baseHeight, pose.bodyLateralZ), baseQuat)
            } else {
                local = Mat4.fromPosQuat(part.localPos, part.localQuat * jointQuat(part.id, pose))
            }
            result[part.id] = Mat4.multiply(parentM, local)
        }
        return result
    }

    fun enterExplode(pose: Go2Pose) {
        lastPose = pose
        explodeBaseline = computeWorldMatrices(pose)
        explodeActive = true
    }

    fun applyExplode(amount: Float, scope: ExplodeScope) {
        if (!explodeActive || explodeBaseline.isEmpty() || !isLoaded) return
        val a = amount.coerceIn(0f, 1.5f)
        val base = explodeBaseline
        val targetWorld = HashMap<String, Mat4>()
        targetWorld["__root__"] = Mat4.identity()
        for (part in assembly.parts) {
            val m = base[part.id] ?: continue
            val dir = explodeDirs[part.id]
            val useDir = dir != null && (scope == ExplodeScope.ALL || part.id.startsWith("FL_"))
            val t = if (useDir && dir != null) Vec3(dir.x * a, dir.y * a, dir.z * a) else Vec3(0f, 0f, 0f)
            targetWorld[part.id] = Mat4.multiply(Mat4.translate(t), m)
        }
        for (part in assembly.parts) {
            val parentKey = part.parent ?: "__root__"
            val tm = targetWorld[part.id] ?: continue
            val pm = targetWorld[parentKey] ?: Mat4.identity()
            val local = Mat4.multiply(Mat4.invertRigid(pm), tm)
            setNodeLocal(part.id, local.translation(), Quat4.fromMatrix(local))
        }
    }

    fun exitExplode() {
        explodeActive = false
        explodeBaseline = emptyMap()
    }

    val isExploding: Boolean get() = explodeActive

    // ---------------------------------------------------------------- isolated inspection clone

    var inspectionRoot: Entity? = null
        private set
    var inspectionPartId: String? = null
        private set
    private var inspectionYaw = 0f
    var inspectionPitch = 0f
        private set
    private var inspectionScale = 1.0f

    fun openIsolatedView(partId: String, pose: Go2Pose): Boolean {
        val c = content ?: return false
        val node = bodyNodes[partId] ?: return false
        closeIsolatedView()
        return try {
            val clone = node.clone(Entity.CloneOptions(recursive = true, shouldShareMaterialInstance = true))
                ?: throw IllegalStateException("clone returned null")
            // Keep only this mechanical part in the clone (remove child body nodes).
            for (other in assembly.parts) {
                if (other.id == partId) continue
                clone.findEntity(other.id)?.removeFromParent()
            }
            // Disable interaction helpers inherited from the live tree.
            for (other in assembly.parts) {
                clone.findEntity("hit_${other.id}")?.let { it.enabled = false }
                clone.findEntity("hl_${other.id}")?.let { it.enabled = false }
            }
            clone.findEntity("hit_$partId")?.apply {
                setName("rotate_handle")
                enabled = true
            }
            clone.findEntity("hl_$partId")?.let { it.enabled = false }
            // Normalize opacity on cloned mesh children.
            clone.getChildren().forEach { child ->
                child.components[OpacityControllerComponent::class.java]?.opacity = 1f
            }
            clone.components[TransformComponent::class.java]?.apply {
                val center = assembly.byId.getValue(partId).bboxCenter
                position = Vector3(-center.x, -center.y, -center.z)
                quaternion = Quat(0f, 0f, 0f, 1f)
            }
            val root = Entity()
            root.setName("inspect_root")
            root.components.set(TransformComponent())
            root.addChild(clone)
            c.addEntity(root)
            inspectionRoot = root
            inspectionPartId = partId
            inspectionYaw = -25f
            inspectionPitch = 0f
            inspectionScale = SPACE_ZOOM
            applyIsolatedTransform()
            Log.i(TAG, "isolated clone created for $partId")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "clone failed: ${t.message}", t)
            false
        }
    }

    fun applyIsolatedTransform() {
        val root = inspectionRoot ?: return
        val tc = root.components[TransformComponent::class.java] ?: return
        // Place the inspection copy at the right-front side of the main assembly.
        tc.position = Vector3(-.015f, .105f, .04f)
        val qYaw = Quat4.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(inspectionYaw.toDouble()).toFloat())
        val qPitch = Quat4.fromAxisAngle(Vec3(1f, 0f, 0f), Math.toRadians(inspectionPitch.toDouble()).toFloat())
        val q = qPitch * qYaw
        tc.quaternion = Quat(q.x, q.y, q.z, q.w)
        val bounds = assembly.byId[inspectionPartId]?.bboxSize ?: return
        val scale = inspectionScale / SPACE_ZOOM * .32f / maxOf(bounds.x, bounds.y, bounds.z, .03f)
        tc.scaleVector = Vector3(scale, scale, scale)
    }

    fun rotateIsolated(yawDelta: Float, pitchDelta: Float) {
        inspectionYaw += yawDelta
        inspectionPitch = (inspectionPitch + pitchDelta).coerceIn(-85f, 85f)
        applyIsolatedTransform()
    }

    fun zoomIsolated(delta: Float) {
        inspectionScale = (inspectionScale + delta).coerceIn(0.65f, 2.9f)
        applyIsolatedTransform()
    }

    fun resetIsolated() {
        inspectionYaw = -25f
        inspectionPitch = 0f
        inspectionScale = SPACE_ZOOM
        applyIsolatedTransform()
    }

    fun closeIsolatedView() {
        val root = inspectionRoot ?: return
        try {
            root.removeFromParent()
            root.destroy()
        } catch (t: Throwable) {
            Log.w(TAG, "closeIsolatedView: ${t.message}")
        }
        inspectionRoot = null
        inspectionPartId = null
    }

    // ---------------------------------------------------------------- challenge tray / assembly

    fun ensureTray(): Entity {
        trayRoot?.let { if (it.valid) return it }
        val c = content ?: error("content not bound")
        val tray = Entity()
        tray.setName("tray_root")
        tray.components.set(TransformComponent())
        val tc = tray.components[TransformComponent::class.java]!!
        // Left of the robot, slightly toward the viewer.
        tc.position = Vector3(-0.22f * SPACE_ZOOM, -0.043f * SPACE_ZOOM, 0.05f * SPACE_ZOOM)
        tc.quaternion = Quat(0f, 0f, 0f, 1f)
        tc.scaleVector = Vector3(0.58f * SPACE_ZOOM, 0.58f * SPACE_ZOOM, 0.58f * SPACE_ZOOM)
        c.addEntity(tray)
        trayRoot = tray
        return tray
    }

    fun destroyTray() {
        val tray = trayRoot ?: return
        try {
            tray.removeFromParent()
            tray.destroy()
        } catch (_: Throwable) {
        }
        trayRoot = null
        trayPlacements.clear()
    }

    private fun traySlotPlacement(partId: String, slotIndex: Int): Pair<Vec3, Quat4> {
        val part = assembly.byId[partId] ?: error("unknown part $partId")
        val col = if (slotIndex == 0) -0.13f else 0.13f
        val row = if (slotIndex < 2) 0f else 0.18f
        val rot = Quat4.fromAxisAngle(Vec3(0f, 1f, 0f), Math.toRadians(-30.0).toFloat())
        val rotatedCenter = rot.rotate(part.bboxCenter)
        val slot = Vec3(col, row, 0f)
        val localPos = Vec3(slot.x - rotatedCenter.x, slot.y - rotatedCenter.y, slot.z - rotatedCenter.z)
        return localPos to rot
    }

    fun detachPart(partId: String, slotIndex: Int) {
        val node = bodyNodes[partId] ?: return
        val part = assembly.byId[partId] ?: return
        val tray = ensureTray()
        if (partId !in challengeBaselineLocal) {
            val tc = node.components[TransformComponent::class.java]
            val bp = tc?.position?.let { Vec3(it.x, it.y, it.z) } ?: part.localPos
            val bq = tc?.quaternion?.let { Quat4(it.x, it.y, it.z, it.w) } ?: part.localQuat
            challengeBaselineLocal[partId] = bp to bq
        }
        node.removeFromParent()
        tray.addChild(node)
        val (localPos, rot) = traySlotPlacement(partId, slotIndex)
        trayPlacements[partId] = Vec3(0f, 0f, 0f) to rot
        setNodeLocal(partId, localPos, rot)
    }

    fun setDetachedSlot(partId: String, slotIndex: Int) {
        val (localPos, rot) = traySlotPlacement(partId, slotIndex)
        trayPlacements[partId] = Vec3(0f, 0f, 0f) to rot
        setNodeLocal(partId, localPos, rot)
    }

    /** Compute the tray world matrix (in SpatialView content space) for a part placed in the tray. */
    fun trayPlacementContentMatrix(partId: String): Mat4? {
        val tray = trayRoot ?: return null
        val trayTc = tray.components[TransformComponent::class.java] ?: return null
        val trayPos = trayTc.position
        val trayScale = trayTc.scaleVector.x
        val trayM = Mat4.fromPosQuat(Vec3(trayPos.x, trayPos.y, trayPos.z), Quat4.IDENTITY)
        val node = bodyNodes[partId] ?: return null
        val tc = node.components[TransformComponent::class.java] ?: return null
        val localPos = tc.position
        val localQ = tc.quaternion
        val localM = Mat4.fromPosQuat(
            Vec3(localPos.x * trayScale, localPos.y * trayScale, localPos.z * trayScale),
            Quat4(localQ.x, localQ.y, localQ.z, localQ.w),
        )
        return Mat4.multiply(trayM, localM)
    }

    /** Current content-space matrix of the robot wrapper. */
    fun wrapperContentMatrix(): Mat4 {
        val tc = wrapper.components[TransformComponent::class.java]!!
        val p = tc.position
        val q = tc.quaternion
        val s = tc.scaleVector
        // Wrapper scale only affects the model; assembly animations run at wrapper scale 1.
        val posM = Mat4.fromPosQuat(
            Vec3(p.x, p.y, p.z),
            Quat4(q.x, q.y, q.z, q.w),
        )
        @Suppress("UNUSED_VARIABLE")
        val scaleFactor = s.x
        return posM
    }

    fun parentNodeFor(partId: String): Entity? {
        val part = assembly.byId[partId] ?: return null
        return part.parent?.let { bodyNodes[it] } ?: wrapper
    }

    fun reparentToOriginal(partId: String) {
        val node = bodyNodes[partId] ?: return
        val parent = parentNodeFor(partId) ?: wrapper
        node.removeFromParent()
        parent.addChild(node)
    }

    fun markPartAttached(partId: String) {
        trayPlacements.remove(partId)
    }

    fun baselineLocal(partId: String): Pair<Vec3, Quat4>? {
        challengeBaselineLocal[partId]?.let { return it }
        val part = assembly.byId[partId] ?: return null
        return part.localPos to part.localQuat
    }

    fun setPartLocal(partId: String, pos: Vec3, quat: Quat4) = setNodeLocal(partId, pos, quat)

    fun restoreBaselineLocal(partId: String) {
        val base = baselineLocal(partId) ?: return
        reparentToOriginal(partId)
        markPartAttached(partId)
        setNodeLocal(partId, base.first, base.second)
    }

    fun clearChallengeBaselines() {
        challengeBaselineLocal.clear()
    }

    /** Root-frame baseline world matrices for the frozen pose (used by attach animation). */
    fun frozenWorldMatrices(pose: Go2Pose): Map<String, Mat4> = computeWorldMatrices(pose)

    fun verifyBaselineError(pose: Go2Pose, tolerance: Float = 1e-3f): Float {
        val expected = computeWorldMatrices(pose)
        val actual = HashMap<String, Mat4>()
        actual["__root__"] = Mat4.identity()
        var maxErr = 0f
        for (part in assembly.parts) {
            if (nodeIsInTray(part.id)) continue
            val tc = bodyNodes[part.id]?.components?.get(TransformComponent::class.java) ?: continue
            val p = tc.position
            val q = tc.quaternion
            val local = Mat4.fromPosQuat(
                Vec3(p.x, p.y, p.z),
                Quat4(q.x, q.y, q.z, q.w),
            )
            val parentKey = part.parent ?: "__root__"
            val pm = actual[parentKey] ?: continue
            val world = Mat4.multiply(pm, local)
            actual[part.id] = world
            val exp = expected[part.id]?.translation() ?: continue
            val err = (world.translation() - exp).length()
            if (err > maxErr) maxErr = err
        }
        return maxErr
    }

    private fun nodeIsInTray(partId: String): Boolean = trayPlacements.containsKey(partId)

    fun logState(tag: String) {
        Log.i(TAG, "$tag loaded=$isLoaded exploding=$explodeActive detach=${trayPlacements.keys}")
    }

    companion object {
        private const val TAG = "MakerSpaceRig"

        /** Default workspace projection (shared with intro transition target). */
        val WORKSPACE_OFFSET = Vec3(-.025f, -.14f, 0f)
        const val WORKSPACE_YAW = -38f
        const val WORKSPACE_SCALE = .88f
        const val SPACE_ZOOM = 1.5f

        /** Explode directions in robot root frame, evaluated at factor 1.0 (meters). */
        private val explodeDirs: Map<String, Vec3> = buildMap {
            val legs = listOf(
                Triple("FL", 1f, -1f),
                Triple("FR", 1f, 1f),
                Triple("RL", -1f, -1f),
                Triple("RR", -1f, 1f),
            )
            for ((p, sx, sz) in legs) {
                put("${p}_hip", Vec3(0.035f * sx, 0.04f, 0.075f * sz))
                put("${p}_thigh", Vec3(0.09f * sx, 0.08f, 0.13f * sz))
                put("${p}_calf", Vec3(0.14f * sx, 0.055f, 0.20f * sz))
            }
        }

        @Suppress("unused")
        private fun nearlyEqual(a: Float, b: Float) = abs(a - b) < 1e-4f
    }
}
