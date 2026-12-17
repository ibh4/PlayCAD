package com.makerspace.robotlab.gallery

import androidx.compose.runtime.*
import com.makerspace.robotlab.robot.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

private fun axis(x:Float,y:Float,z:Float,degrees:Float)=
    Quat4.fromAxisAngle(Vec3(x,y,z),degrees*.017453292f)

fun Quat4.sdkRotation()=Quat(x,y,z,w)

/** Local +Y follows the limb. Shoulder to elbow 32 cm, elbow to wrist 24.5 cm. */
class ArmDemo(private val arm:Entity, private val tool:Entity, private val grip:Gripper,
              private val firstPerson:Boolean=false) {
    private val hand=checkNotNull(arm.findEntity("RightHand"))
    private val upper=checkNotNull(arm.findEntity("UpperArm")?.components?.get(TransformComponent::class.java))
    private val handTransform=checkNotNull(hand.components[TransformComponent::class.java])
    private val toolTransform=checkNotNull(tool.components[TransformComponent::class.java])
    private var elapsed=0f
    private var blend=0f
    private var automatic=false
    private var wasRunning=false
    private var phase=0f
    private var fixedGrip:Float?=null
    var active by mutableStateOf(false)
        private set
    var mechanical by mutableStateOf(false)
        private set
    var playing by mutableStateOf(true)
    var slow by mutableStateOf(false)
    var wrist=Vec3(0f,0f,0f)
        private set
    var rotation=Quat4.IDENTITY
        private set
    init {
        arm.enabled=false
        if(!firstPerson) {
            arm.addRotationHandle(Vector3(0f,-.025f,0f),Vector3(.16f,.44f,.11f))
            arm.findEntity("UpperArm")?.addRotationHandle(Vector3(0f,-.16f,0f),Vector3(.115f,.32f,.115f))
        }
    }

    fun start() {
        wasRunning=grip.running
        active=true
        mechanical=false
        blend=0f
        elapsed=0f
        phase=0f
        fixedGrip=null
        playing=true
        slow=false
        automatic=true
        arm.enabled=true
        pose()
        tick(0f)
    }

    fun select(claw:Boolean) {
        automatic=false
        mechanical=claw
    }

    fun hold(straight:Boolean) {
        playing=false
        phase=if(straight) 2f else 0f
        tick(0f)
    }

    fun pinch(closed:Boolean) {
        playing=false
        fixedGrip=if(closed) 1f else 0f
        grip.pinch(checkNotNull(fixedGrip))
    }

    fun tick(dt:Float) {
        if(playing) {
            elapsed+=dt
            if(automatic && elapsed>=1.65f) select(true)
            fixedGrip=null
            phase=(phase+dt*(if(slow) .38f else 1f))%5.6f
        }
        val next=(blend+(if(mechanical) dt else -dt)/.72f).coerceIn(0f,1f)
        if(next!=blend) { blend=next; pose() }
        fun ramp(start:Float,end:Float)=smoothStep(((phase-start)/(end-start)).coerceIn(0f,1f))
        val reach=ramp(.28f,2.02f)-ramp(2.92f,4.65f)
        val close=ramp(2.08f,2.69f)-ramp(4.78f,5.38f)
        if(blend>.5f) grip.pinch(fixedGrip ?: close)
        val shoulder=axis(0f,1f,0f,-5f+16f*reach)*axis(1f,0f,0f,-117f+32f*reach)
        rotation=axis(0f,1f,0f,27f-11f*reach)*axis(1f,0f,0f,-39f-39f*reach)*
            axis(0f,1f,0f,143f+24f*reach)
        wrist=shoulder.rotate(Vec3(0f,.32f,0f))+rotation.rotate(Vec3(0f,.245f,0f))
        upper.quaternion=(rotation.conjugate()*shoulder).sdkRotation()
    }

    private fun pose() {
        hand.enabled=blend<.5f
        tool.enabled=blend>=.5f
        val a=smoothStep(kotlin.math.abs(2f*blend-1f)).coerceAtLeast(.002f)
        val tc=if(hand.enabled) handTransform else toolTransform
        tc.scaleVector=Vector3(.44f+.56f*a,a,.44f+.56f*a)
    }

    fun stop() {
        active=false
        arm.enabled=false
        tool.enabled=true
        toolTransform.scaleVector=Vector3(1f,1f,1f)
        grip.running=wasRunning
        grip.tick(0f)
    }
}
