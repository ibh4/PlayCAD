package com.makerspace.robotlab.room

import android.util.Log
import androidx.compose.runtime.*
import com.makerspace.robotlab.gallery.Gripper
import com.makerspace.robotlab.robot.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandTrackingProvider
import kotlinx.coroutines.CancellationException

const val HAND_PERMISSION="com.picovr.permission.HAND_TRACKING"

@Composable
fun WristGrip(p:Placement, anchor:Entity, model:Entity, grip:Gripper) {
    LaunchedEffect(p,model) {
        var provider:HandTrackingProvider?=null
        try {
            val tracker=HandTrackingProvider()
            provider=tracker
            val tc=checkNotNull(model.components[TransformComponent::class.java])
            model.enabled=false
            tracker.start()
            var filtered:Quat4?=null
            var closure=0f
            var lastSample=0L
            var lastData:Any?=null
            while(true) {
                val now=withFrameNanos { it }
                val sample=tracker.latestData
                if(sample !== lastData) { lastSample=now; lastData=sample }
                val hand=sample?.right
                val pose=if(hand==null || now-lastSample>300_000_000L) null else {
                    fun point(i:Index):Vec3 {
                        val v=anchor.convertPositionFrom(hand[i].position,null)
                        return Vec3(v.x,v.y,v.z)
                    }
                    wristPose(point(Index.WRIST),point(Index.MIDDLE_PROXIMAL),point(Index.INDEX_PROXIMAL),
                        point(Index.LITTLE_PROXIMAL),point(Index.THUMB_TIP),point(Index.INDEX_TIP))
                }
                if(pose==null) {
                    if(p.tracked) model.enabled=false
                    p.tracked=false
                    filtered=null
                    continue
                }
                val q=filtered?.let { Quat4.slerp(it,pose.rotation,.55f) } ?: pose.rotation
                closure=if(filtered==null) pose.closed else closure+.45f*(pose.closed-closure)
                filtered=q
                tc.position=Vector3(pose.wrist.x,pose.wrist.y,pose.wrist.z)
                tc.quaternion=Quat(q.x,q.y,q.z,q.w)
                tc.scaleVector=Vector3(1.15f,1.15f,1.15f)
                grip.pinch(closure)
                if(!p.tracked) model.enabled=true
                p.tracked=true
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) {
            Log.w("PlayCADRoom","Hand input unavailable",e)
            p.handNotice="手部追踪不可用，请检查系统设置。"
            p.wear=false
        } finally {
            runCatching { provider?.stop() }
            p.tracked=false
            if(RoomSession.current===p) {
                model.enabled=true
                model.components[TransformComponent::class.java]?.let { p.place(it) }
                grip.pinch(0f)
            }
        }
    }
}
