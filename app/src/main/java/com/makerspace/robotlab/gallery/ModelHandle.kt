package com.makerspace.robotlab.gallery

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

// GLB minimum Y in metres, including outline shells. Go2 uses foot IK.
val GalleryModelSpec.baseY get() = when(id) {
    "anybotics_anymal_c" -> -.017f
    "panda" -> -.006f
    "unitree_h1" -> .016f
    "spot" -> .057f
    "gripper" -> -.00324f
    "g1","perseverance" -> .001f
    "shadow_hand" -> -.069f
    "v8" -> -.230f
    else -> 0f
}

// A single padded target remains stable while legs and pistons move.
fun GalleryModelSpec.attachHandle(parent:Entity) {
    val size=when(id) {
        "go2" -> Vector3(.68f,.46f,.37f)
        "anybotics_anymal_c" -> Vector3(1.07f,.93f,.67f)
        "panda" -> Vector3(.36f,1.13f,.30f)
        "unitree_h1" -> Vector3(.46f,1.80f,.54f)
        "spot" -> Vector3(.89f,.80f,.47f)
        "gripper" -> Vector3(.16f,.19f,.08f)
        "g1" -> Vector3(.46f,1.33f,.38f)
        "perseverance" -> Vector3(2.72f,1.86f,3.12f)
        "shadow_hand" -> Vector3(.47f,.18f,.21f)
        else -> Vector3(.64f,.56f,.73f)
    }
    parent.addRotationHandle(Vector3(center.x,baseY+size.y/2,center.z),size)
}

fun Entity.addRotationHandle(position:Vector3,size:Vector3) {
    val handle=Entity()
    handle.setName("rotate_handle")
    handle.components.set(TransformComponent(position,Quat(),Vector3(1f,1f,1f)))
    handle.components.set(CollisionComponent(collisionShape=listOf(ShapeResource.createBox(size)),physicsMaterial=PhysicsMaterialResource()))
    handle.components.set(InteractableComponent())
    addChild(handle)
}

