package com.makerspace.robotlab.gallery

import android.content.Context
import com.makerspace.robotlab.robot.Vec3
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.json.JSONObject

data class LessonPart(val id:String, val title:String, val hint:String, val center:Vec3, val size:Vec3) {
    val scale get() = .36f / maxOf(size.x,size.y,size.z,.005f)

    fun attachHit(node: Entity) {
        val hit = Entity()
        hit.setName("study_$id")
        hit.components.set(TransformComponent(Vector3(center.x,center.y,center.z),Quat(),Vector3(1f,1f,1f)))
        val bounds=Vector3(size.x.coerceAtLeast(.005f),size.y.coerceAtLeast(.005f),size.z.coerceAtLeast(.005f))
        hit.components.set(CollisionComponent(collisionShape=listOf(ShapeResource.createBox(bounds)),physicsMaterial=PhysicsMaterialResource()))
        hit.components.set(InteractableComponent())
        hit.components.set(HoverEffectComponent())
        node.addChild(hit)
    }

    // Only clone the direct visual children. Descendant joints belong to other lessons.
    fun copyVisuals(node: Entity): Entity {
        val root=Entity()
        root.components.set(TransformComponent())
        val visuals=node.getChildren().filter { it.getName()?.startsWith("${id}__")==true }
        check(visuals.isNotEmpty()) { "No visuals for $id" }
        for (child in visuals) {
            val copy=checkNotNull(child.clone(Entity.CloneOptions(recursive=true,shouldShareMaterialInstance=true)))
            root.addChild(copy)
        }
        return root
    }
}

fun lessons(context:Context):Map<String,List<LessonPart>> {
    val json=JSONObject(context.assets.open("models/lessons.json").bufferedReader().use { it.readText() })
    return json.keys().asSequence().associateWith { key ->
        val array=json.getJSONArray(key)
        List(array.length()) { i ->
            val part=array.getJSONObject(i)
            fun vec(k:String)=part.getJSONArray(k).let {
                Vec3(it.getDouble(0).toFloat(),it.getDouble(1).toFloat(),it.getDouble(2).toFloat())
            }
            val lo=vec("lo")
            val hi=vec("hi")
            LessonPart(part.getString("id"),part.getString("title"),part.getString("hint"),(lo+hi)*.5f,hi-lo)
        }
    }
}
