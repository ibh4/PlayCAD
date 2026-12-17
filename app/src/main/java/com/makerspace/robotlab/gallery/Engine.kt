package com.makerspace.robotlab.gallery

import android.content.res.AssetManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.json.JSONObject
import kotlin.math.sin
import kotlin.math.cos

/** The exported poses cover one crank revolution at 2° intervals. */
class Engine(assets:AssetManager, root:Entity) {
    private val data=JSONObject(assets.open("models/gallery/v8.json").bufferedReader().use{it.readText()})
    private val frames=data.getJSONArray("frames")
    private val parts=data.getJSONArray("parts")
    private val shell=checkNotNull(root.findEntity("housing"))
    private val targets=List(frames.getJSONArray(0).length()) { i ->
        val node=checkNotNull(root.findEntity(parts.getJSONObject(i).getString("id")))
        checkNotNull(node.components[TransformComponent::class.java])
    }
    var running by mutableStateOf(true)
    var slow by mutableStateOf(false)
    var covered by mutableStateOf(false)
        private set
    private var cursor=0f
    init { shell.enabled=false }

    fun cover() {
        covered=!covered
        shell.enabled=covered
    }

    fun step() {
        running=false
        advance(7.5f)
    }

    fun tick(seconds:Float) {
        if(running) advance(seconds * if(slow) 22.5f else 90f)
    }

    private fun advance(amount:Float) {
        val before=cursor.toInt()
        cursor=(cursor+amount)%frames.length()
        if(cursor.toInt()==before)return
        val pose=frames.getJSONArray(cursor.toInt())
        targets.forEachIndexed { i,tc ->
            val v=pose.getJSONArray(i)
            val a=v.getDouble(3)*.5
            tc.position=Vector3(v.getDouble(0).toFloat(),v.getDouble(1).toFloat(),v.getDouble(2).toFloat())
            tc.quaternion=Quat(0f,0f,sin(a).toFloat(),cos(a).toFloat())
        }
    }
}
