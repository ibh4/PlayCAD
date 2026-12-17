package com.makerspace.robotlab.data

import com.makerspace.robotlab.robot.Quat4
import com.makerspace.robotlab.robot.Vec3
import org.json.JSONObject

data class JointSpec(
    val name: String,
    val axis: Vec3,
    val min: Float,
    val max: Float,
    val limited: Boolean,
    val home: Float,
    val qposAddr: Int,
) {
    val labelCn: String
        get() = when {
            name.contains("hip") -> "髋关节（外展/内收）"
            name.contains("thigh") -> "大腿关节（前后摆动）"
            name.contains("calf") -> "小腿关节（膝关节弯曲）"
            else -> name
        }
}

data class PartSpec(
    val id: String,
    val nameCn: String,
    val roleCn: String,
    val parent: String?,
    val localPos: Vec3,
    val localQuat: Quat4,
    val bboxMin: Vec3,
    val bboxMax: Vec3,
    val meshes: List<String>,
    val materials: List<String>,
    val joints: List<JointSpec>,
) {
    val bboxCenter: Vec3
        get() = Vec3(
            (bboxMin.x + bboxMax.x) * 0.5f,
            (bboxMin.y + bboxMax.y) * 0.5f,
            (bboxMin.z + bboxMax.z) * 0.5f,
        )
    val bboxSize: Vec3
        get() = Vec3(
            (bboxMax.x - bboxMin.x),
            (bboxMax.y - bboxMin.y),
            (bboxMax.z - bboxMin.z),
        )
    val isLegSegment: Boolean
        get() = id != "base"
}

data class RobotAssembly(
    val modelId: String,
    val glbAsset: String,
    val parts: List<PartSpec>,
    val byId: Map<String, PartSpec>,
    val homeBasePos: Vec3,
    val homeJointRad: Map<String, Float>,
    val baseLocalPosInGlb: Vec3,
    val hierarchyEdges: Map<String, String?>,
) {
    fun childrenOf(id: String): List<PartSpec> = parts.filter { it.parent == id }

    /** Adjacent parts: parent + direct children (for inspector). */
    fun neighborsOf(id: String): List<PartSpec> {
        val p = byId[id] ?: return emptyList()
        val list = mutableListOf<PartSpec>()
        p.parent?.let { byId[it]?.let(list::add) }
        list.addAll(childrenOf(id))
        return list
    }

    /**
     * Validate whether [selected] can be mounted onto the current attached set.
     * Returns the mounting order (parents before children) or a failure with missing bridge parts.
     */
    fun validateMount(
        selected: List<String>,
        detached: Set<String>,
        attached: Set<String>,
    ): MountValidation {
        if (selected.isEmpty()) {
            return MountValidation.Invalid("请先选择要拼装的零件", null)
        }
        val attachedOnBody = attached.filter { it !in detached }.toSet()
        val notSelectable = selected.filter { it !in detached }
        if (notSelectable.isNotEmpty()) {
            val names = notSelectable.joinToString("、") { byId[it]?.nameCn ?: it }
            return MountValidation.Invalid(
                "「$names」仍固定在机身上，与本次待装零件不在同一拆卸链，无法参与试拼",
                null,
            )
        }
        // Every selected part must connect to attached body either directly or through selected parts.
        // Walk each selected part's ancestor chain until hitting attached body or another selected part.
        val selectedSet = selected.toSet()
        val missing = mutableListOf<String>()
        for (id in selected) {
            var cur = byId[id]?.parent
            var connected = false
            while (cur != null) {
                if (cur in attachedOnBody) {
                    connected = true
                    break
                }
                if (cur in selectedSet) {
                    connected = true
                    break
                }
                if (cur in detached) {
                    // a detached part on the chain that is not selected -> missing bridge
                    missing.add(cur)
                    break
                }
                cur = byId[cur]?.parent
            }
            if (!connected && missing.isEmpty()) {
                return MountValidation.Invalid("「${byId[id]?.nameCn ?: id}」与原机身没有连接关系", null)
            }
        }
        if (missing.isNotEmpty()) {
            val m = missing.distinct()
            val names = m.joinToString("、") { byId[it]?.nameCn ?: it }
            return MountValidation.Invalid(
                "无法直接拼装：缺少中间连接件「$names」，请先选上它再试拼",
                m,
            )
        }
        // Mounting order: shallowest depth first (parent before child).
        fun depth(id: String): Int {
            var d = 0
            var cur = byId[id]?.parent
            while (cur != null) {
                d++
                cur = byId[cur]?.parent
            }
            return d
        }
        val ordered = selected.sortedBy { depth(it) }
        return MountValidation.Valid(ordered)
    }
}

sealed class MountValidation {
    data class Valid(val ordered: List<String>) : MountValidation()
    data class Invalid(val reason: String, val missing: List<String>?) : MountValidation()
}

object Go2Catalog {
    const val MODEL_ID = "go2"
    const val GLB_ASSET = "models/go2/go2.glb"
    const val ASSEMBLY_ASSET = "models/go2/assembly.json"
    const val DISPLAY_NAME = "宇树 Go2 四足机器狗"
    const val SOURCE_NOTE =
        "模型来源：MuJoCo Menagerie · unitree_go2（commit c78175e2），BSD-3-Clause 许可，由 MJCF 真实视觉网格转换为 GLB，未替换为简化模型。"

    private val partNames = mapOf(
        "base" to ("机身" to "躯干主体，集成主控、电池、传感器与散热结构。"),
        "FL_hip" to ("左前髋关节" to "连接机身与左前腿，负责外展与内收。"),
        "FL_thigh" to ("左前大腿" to "驱动左前腿前后摆动，是迈步的主要动力段。"),
        "FL_calf" to ("左前小腿" to "通过膝关节弯曲抬起足端，落地时缓冲支撑。"),
        "FR_hip" to ("右前髋关节" to "连接机身与右前腿，负责外展与内收。"),
        "FR_thigh" to ("右前大腿" to "驱动右前腿前后摆动，是迈步的主要动力段。"),
        "FR_calf" to ("右前小腿" to "通过膝关节弯曲抬起足端，落地时缓冲支撑。"),
        "RL_hip" to ("左后髋关节" to "连接机身与左后腿，负责外展与内收。"),
        "RL_thigh" to ("左后大腿" to "驱动左后腿前后摆动，提供后肢推进力。"),
        "RL_calf" to ("左后小腿" to "通过膝关节弯曲抬起足端，落地时缓冲支撑。"),
        "RR_hip" to ("右后髋关节" to "连接机身与右后腿，负责外展与内收。"),
        "RR_thigh" to ("右后大腿" to "驱动右后腿前后摆动，提供后肢推进力。"),
        "RR_calf" to ("右后小腿" to "通过膝关节弯曲抬起足端，落地时缓冲支撑。"),
    )

    fun parse(assemblyJson: String): RobotAssembly {
        val root = JSONObject(assemblyJson)
        val partsArr = root.getJSONArray("parts")
        val parts = ArrayList<PartSpec>(partsArr.length())
        for (i in 0 until partsArr.length()) {
            val p = partsArr.getJSONObject(i)
            val id = p.getString("id")
            val pos = p.getJSONArray("local_position")
            val quat = p.getJSONArray("local_quaternion_xyzw")
            val bmin = p.getJSONArray("bbox_local_min_gltf")
            val bmax = p.getJSONArray("bbox_local_max_gltf")
            val meshes = p.getJSONArray("meshes")
            val mats = p.getJSONArray("materials")
            val jointsArr = p.getJSONArray("joints")
            val joints = ArrayList<JointSpec>()
            for (j in 0 until jointsArr.length()) {
                val jo = jointsArr.getJSONObject(j)
                val axis = jo.getJSONArray("axis_gltf")
                val range = jo.getJSONArray("range")
                joints.add(
                    JointSpec(
                        name = jo.getString("name"),
                        axis = Vec3(axis.getDouble(0).toFloat(), axis.getDouble(1).toFloat(), axis.getDouble(2).toFloat()),
                        min = range.getDouble(0).toFloat(),
                        max = range.getDouble(1).toFloat(),
                        limited = jo.optBoolean("limited", true),
                        home = jo.getDouble("qpos_initial").toFloat(),
                        qposAddr = jo.getInt("qpos_addr"),
                    )
                )
            }
            val meta = partNames[id] ?: (id to "")
            parts.add(
                PartSpec(
                    id = id,
                    nameCn = meta.first,
                    roleCn = meta.second,
                    parent = if (p.isNull("parent")) null else p.getString("parent"),
                    localPos = Vec3(pos.getDouble(0).toFloat(), pos.getDouble(1).toFloat(), pos.getDouble(2).toFloat()),
                    localQuat = Quat4(
                        quat.getDouble(0).toFloat(),
                        quat.getDouble(1).toFloat(),
                        quat.getDouble(2).toFloat(),
                        quat.getDouble(3).toFloat(),
                    ),
                    bboxMin = Vec3(bmin.getDouble(0).toFloat(), bmin.getDouble(1).toFloat(), bmin.getDouble(2).toFloat()),
                    bboxMax = Vec3(bmax.getDouble(0).toFloat(), bmax.getDouble(1).toFloat(), bmax.getDouble(2).toFloat()),
                    meshes = List(meshes.length()) { meshes.getString(it) },
                    materials = List(mats.length()) { mats.getString(it) },
                    joints = joints,
                )
            )
        }
        val base = parts.first { it.id == "base" }
        val kfPos = root.optJSONArray("keyframe_base_position_gltf")
        val homeBase = if (kfPos != null) {
            Vec3(kfPos.getDouble(0).toFloat(), kfPos.getDouble(1).toFloat(), kfPos.getDouble(2).toFloat())
        } else {
            base.localPos
        }
        val homeJoints = HashMap<String, Float>()
        parts.forEach { p -> p.joints.forEach { homeJoints[it.name] = it.home } }
        return RobotAssembly(
            modelId = MODEL_ID,
            glbAsset = GLB_ASSET,
            parts = parts,
            byId = parts.associateBy { it.id },
            homeBasePos = homeBase,
            homeJointRad = homeJoints,
            baseLocalPosInGlb = base.localPos,
            hierarchyEdges = parts.associate { it.id to it.parent },
        )
    }
}
