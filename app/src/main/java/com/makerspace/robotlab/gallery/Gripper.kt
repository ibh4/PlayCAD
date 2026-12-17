package com.makerspace.robotlab.gallery

import androidx.compose.runtime.*
import com.makerspace.robotlab.robot.Quat4
import com.makerspace.robotlab.robot.Vec3
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import kotlin.math.PI
import kotlin.math.cos

/** Unloaded parallel grasp. Local MJCF Z becomes glTF Y. Mirrored rest
 * frames reverse the follower rotation, keeping the fingertips parallel. */
class Gripper(root:Entity) {
    private val joints=listOf("left","right").flatMap { side ->
        listOf("driver","spring_link","follower").map { part ->
            val node=checkNotNull(root.findEntity("${side}_$part"))
            val tc=checkNotNull(node.components[TransformComponent::class.java])
            tc to tc.quaternion.let { Quat4(it.x,it.y,it.z,it.w) }
        }
    }
    var running by mutableStateOf(true)
    var slow by mutableStateOf(false)
    private var phase=0.0

    fun hold(closed:Boolean) {
        running=false
        phase=if(closed) PI else 0.0
        applyPose()
    }

    fun tick(seconds:Float) {
        if (!running) return
        phase=(phase+seconds*PI/(if(slow) 5.4 else 1.8))%(2*PI)
        applyPose()
    }

    private fun applyPose() = pinch(.5f*(1f-cos(phase).toFloat()))

    fun pinch(amount:Float) {
        val turn=Quat4.fromAxisAngle(Vec3(0f,1f,0f),.78f*amount.coerceIn(0f,1f))
        for ((tc,rest) in joints) {
            val q=rest*turn
            tc.quaternion=Quat(q.x,q.y,q.z,q.w)
        }
    }
}
