package com.makerspace.robotlab.room

import android.util.Log
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.makerspace.robotlab.data.Go2Catalog
import com.makerspace.robotlab.gallery.Engine
import com.makerspace.robotlab.gallery.Gripper
import com.makerspace.robotlab.gallery.baseY
import com.makerspace.robotlab.gallery.attachHandle
import com.makerspace.robotlab.gallery.GalleryModelSpec
import com.makerspace.robotlab.robot.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val ROOM_STAGE = "PlayCadRoom"

// One stage per application. Only the placement state crosses containers, never ECS handles.
object RoomSession {
    var current by mutableStateOf<Placement?>(null)
    var warning by mutableStateOf<String?>(null)
    fun finish(p: Placement) {
        if (current === p) current = null
    }
}

class Placement(val model: GalleryModelSpec, val firstPerson:Boolean=false) {
    var reach by mutableStateOf<com.makerspace.robotlab.gallery.ArmDemo?>(null)
    val dog = model.id == "go2"
    val rover = model.id == "perseverance"
    private val initialDistance = if (rover) 4.8f else 2.85f
    var wear by mutableStateOf(false)
    var tracked by mutableStateOf(false)
    var handNotice by mutableStateOf<String?>(null)
    var dragging by mutableStateOf(false)

    fun drag(dx:Float,dy:Float,dz:Float) {
        if(walking) stop()
        dragging=true
        // Project vertical ray motion onto the chosen horizontal surface.
        val gain=(distance/(1.5f-heightCm*.01f).coerceAtLeast(.6f)).coerceIn(1f,3.5f)
        val next=(distance-dy*gain-dz).coerceIn(if(rover) 3f else 1f,7f)
        left=(left*next/distance+dx).coerceIn(-3f,3f)
        distance=next
    }

    var ready by mutableStateOf(false)
    var error by mutableStateOf(false)
    var expanded by mutableStateOf(false)
    var heightCm by mutableIntStateOf(0)
    var left by mutableFloatStateOf(0f)
    var distance by mutableFloatStateOf(initialDistance)
    var yaw by mutableFloatStateOf(model.yaw)
    var scale by mutableFloatStateOf(1f)
    var walking by mutableStateOf(false)
    var engineRunning by mutableStateOf(true)

    private var lastBodyX=0f
    fun step(bodyX:Float):Vec3 {
        lastBodyX=bodyX
        val advance=bodyX*scale
        val angle=Math.toRadians(yaw.toDouble())
        val x=(left+kotlin.math.cos(angle).toFloat()*advance).coerceIn(-3f,3f)
        val depth=(distance+kotlin.math.sin(angle).toFloat()*advance).coerceIn(1f,7f)
        return Vec3(x,heightCm*.01f,-depth)
    }
    fun stop() {
        val end=step(lastBodyX)
        left=end.x
        distance=-end.z
        lastBodyX=0f
        walking=false
    }

    fun reset() {
        heightCm=0
        left=0f
        distance=initialDistance
        yaw=model.yaw
        scale=1f
        walking=false
    }

    fun place(tc: TransformComponent) {
        val q=Quat4.fromAxisAngle(Vec3(0f,1f,0f),Math.toRadians(yaw.toDouble()).toFloat())
        val pivot=q.rotate(Vec3(model.center.x,model.baseY,model.center.z)*scale)
        tc.position=Vector3(left-pivot.x,heightCm*.01f-pivot.y,-distance-pivot.z)
        tc.quaternion=Quat(q.x,q.y,q.z,q.w)
        tc.scaleVector=Vector3(scale,scale,scale)
    }
}

@Composable
fun RoomStage() {
    val p=RoomSession.current ?: return
    val assets=LocalContext.current.assets
    var handRig by remember(p) { mutableStateOf<Triple<Entity,Entity,Gripper>?>(null) }
    var dog by remember(p) { mutableStateOf<RobotRig?>(null) }
    var tick by remember(p) { mutableStateOf<((Float)->Unit)?>(null) }
    var root by remember(p) { mutableStateOf<TransformComponent?>(null) }
    DisposableEffect(p) { onDispose { RoomSession.finish(p) } }
    if(p.firstPerson) {
        ReachStage(p)
        return
    }
    val context=LocalContext.current
    val density=LocalDensity.current
    val converter=LocalPhysicalLengthConverter.current
    fun meters(px:Float)=with(density) { converter.dpToLength(px.toDp(),LengthUnit.Meters) }
    SpatialView(modifier=Modifier.pointerInput(p,density,converter,p.wear) {
        if(p.wear) return@pointerInput
        detectSpatialDragGesture(context,TargetEntity.any(),
            onDragStart={ _,_ -> if(p.walking) p.stop(); p.dragging=true },
            onDragEnd={ p.dragging=false; Log.i("PlayCADRoom","Placed ${p.model.id} x=${p.left} depth=${p.distance}") },
            onDragCancel={ p.dragging=false }
        ) { event ->
            val delta=event.dragAmount
            p.drag(meters(delta.x),meters(delta.y),meters(delta.z))
        }
    },initial={ content,_ ->
        try {
            val loaded=withContext(Dispatchers.IO) {
                Entity.load("asset://"+if(p.dog) Go2Catalog.GLB_ASSET else p.model.asset)
            }
            if (RoomSession.current !== p) {
                loaded.destroy()
            } else {
                if (p.dog) {
                    val rig=RobotRig(Go2Catalog.parse(assets.open(Go2Catalog.ASSEMBLY_ASSET).bufferedReader().use{it.readText()}))
                    rig.bind(content,loaded,Go2Kinematics.standPose())
                    rig.applyIntroTransform(Vec3(0f,0f,-p.distance),p.yaw,1f,Go2Kinematics.standPose())
                    p.model.attachHandle(rig.wrapper)
                    dog=rig
                } else {
                    val wrapper=Entity()
                    val tc=TransformComponent()
                    wrapper.components.set(tc)
                    wrapper.addChild(loaded)
                    p.model.attachHandle(wrapper)
                    p.place(tc)
                    if(p.model.id=="gripper") {
                        val anchor=Entity()
                        anchor.components.set(TransformComponent())
                        anchor.addChild(wrapper)
                        content.addEntity(anchor)
                        val claw=Gripper(loaded)
                        tick=claw::tick
                        handRig=Triple(anchor,wrapper,claw)
                    } else content.addEntity(wrapper)
                    if(p.model.id=="v8") tick=Engine(assets,loaded)::tick
                    root=tc
                }
                p.ready=true
                Log.i("PlayCADRoom","Ready: ${p.model.id}")
            }
        } catch(t:CancellationException) { throw t }
        catch(t:Throwable) { Log.e("PlayCADRoom","Load failed",t); p.error=true }
    })
    LaunchedEffect(root,p.left,p.distance,p.yaw,p.scale,p.heightCm) {
        root?.let { p.place(it) }
    }
    handRig?.let { (anchor,model,grip) ->
        DisposableEffect(model,p.wear) {
            model.findEntity("rotate_handle")?.enabled=!p.wear
            onDispose { }
        }
        if(p.wear) WristGrip(p,anchor,model,grip)
    }
    LaunchedEffect(tick,p.engineRunning,p.wear) {
        val advance=tick ?: return@LaunchedEffect
        if(!p.engineRunning || p.wear) return@LaunchedEffect
        var last=withFrameNanos { it }
        while (true) {
            val now=withFrameNanos { it }
            advance(((now-last)*1e-9f).coerceIn(0f,.05f))
            last=now
        }
    }
    LaunchedEffect(dog,p.walking,p.left,p.distance,p.yaw,p.scale,p.heightCm) {
        val rig=dog ?: return@LaunchedEffect
        fun apply(pose:Go2Pose) {
            rig.applyIntroTransform(p.step(pose.bodyX),p.yaw,p.scale,pose.copy(bodyX=0f))
        }
        if(!p.walking) { apply(Go2Kinematics.standPose()); return@LaunchedEffect }
        val start=withFrameNanos { it }
        val duration=MotionClip.WALK.duration
        var time=0f
        while (time<duration) {
            time=((withFrameNanos { it }-start)*1e-9f).coerceAtMost(duration)
            if (!p.walking) return@LaunchedEffect
            apply(Go2Kinematics.poseFor(MotionClip.WALK,time,true))
        }
        p.stop()
    }
}
