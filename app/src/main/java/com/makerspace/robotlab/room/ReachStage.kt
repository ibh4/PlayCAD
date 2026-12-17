package com.makerspace.robotlab.room

import androidx.compose.runtime.*
import com.makerspace.robotlab.gallery.*
import com.makerspace.robotlab.robot.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.content.SpatialView
import kotlinx.coroutines.*

/** Head-relative preview. Only the simulated arm animates, never the room or camera. */
@Composable
fun ReachStage(p:Placement) {
    var anchor by remember { mutableStateOf<Entity?>(null) }
    var wrist by remember { mutableStateOf<TransformComponent?>(null) }
    SpatialView(initial={ content,_ ->
        try {
            val (arm,claw)=withContext(Dispatchers.IO) {
                Entity.load("asset://models/arm.glb") to Entity.load("asset://"+p.model.asset)
            }
            val root=Entity().apply { components.set(TransformComponent()) }
            val tc=TransformComponent()
            val frame=Entity().apply { components.set(tc); enabled=false }
            val mount=Entity().apply { components.set(TransformComponent()); addChild(claw) }
            frame.addChild(arm)
            frame.addChild(mount)
            root.addChild(frame)
            val demo=ArmDemo(arm,mount,Gripper(claw),true)
            demo.start()
            content.addEntity(root)
            anchor=root
            wrist=tc
            p.reach=demo
            p.ready=true
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { android.util.Log.e("PlayCADRoom","Arm preview",e); p.error=true }
    })
    LaunchedEffect(anchor,wrist,p.reach) {
        val root=anchor ?: return@LaunchedEffect
        val tc=wrist ?: return@LaunchedEffect
        val demo=p.reach ?: return@LaunchedEffect
        val tracker=HMDTrackingProvider()
        try {
            tracker.start()
            var last=withFrameNanos { it }
            val frame=root.getChildren().first()
            while(true) {
                val now=withFrameNanos { it }
                val dt=((now-last)*1e-9f).coerceIn(0f,.06f)
                last=now
                val hmd=tracker.latestData?.hmdPose ?: continue
                val eye=root.convertPositionFrom(hmd.position,null)
                val head=root.convertRotationFrom(hmd.rotation,null).let { Quat4(it.x,it.y,it.z,it.w) }
                demo.tick(dt)
                val pos=head.rotate(Vec3(.215f,-.188f,.038f)+demo.wrist)
                tc.position=Vector3(eye.x+pos.x,eye.y+pos.y,eye.z+pos.z)
                tc.quaternion=(head*demo.rotation).sdkRotation()
                if(!frame.enabled) frame.enabled=true
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { android.util.Log.e("PlayCADRoom","View pose",e);p.error=true }
        finally { tracker.stop() }
    }
}
