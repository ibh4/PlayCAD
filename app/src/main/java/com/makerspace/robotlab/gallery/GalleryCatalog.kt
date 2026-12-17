package com.makerspace.robotlab.gallery

import com.makerspace.robotlab.R
import com.makerspace.robotlab.robot.Vec3

/** Surface previews share the same geometry as the GLBs. Centers are in glTF Y-up meters. */
data class GalleryModelSpec(
    val id: String, val title: String, val image: Int, val hint: String,
    val scale: Float, val center: Vec3, val yaw: Float = -48f,
) {
    val asset get() = if (id == "perseverance") "models/exhibits/perseverance.glb" else "models/gallery/$id.glb"
}
object GalleryCatalog {
    val specs = listOf(
        GalleryModelSpec("go2","Go2 机器狗",R.drawable.pc_go2,"",1f,Vec3(0f,0f,0f)),
        GalleryModelSpec("g1","G1 人形",R.drawable.pc_g1,"看看膝盖弯曲时，脚踝需要怎样配合才能让脚掌贴地？",.44f,Vec3(.147f,.662f,0f)),
        GalleryModelSpec("spot","Spot 四足",R.drawable.pc_spot,"转到侧面，比较前后腿的弯曲方向。腿的折叠方式会改变脚能到达的范围。",.65f,Vec3(.006f,.451f,0f)),
        GalleryModelSpec("panda","Panda 机械臂",R.drawable.pc_panda,"找到末端夹爪。机械臂可用不同的关节角度组合，让夹爪到达同一位置。",.50f,Vec3(.013f,.557f,0f)),
        GalleryModelSpec("perseverance","毅力号",R.drawable.pc_perseverance,"数数左右两边各有几个轮子。摇臂与转向架能让车轮适应起伏的地面。NASA / JPL",.177f,Vec3(0f,.423f,-.182f)),
        GalleryModelSpec("shadow_hand","Shadow 灵巧手",R.drawable.pc_shadow_hand,"试着找到拇指的转轴。拇指能与其他指头相对，才方便捏起小物体。",1.35f,Vec3(.224f,0f,-.024f),-28f),
        GalleryModelSpec("unitree_h1","H1 人形",R.drawable.pc_unitree_h1,"比较髋、膝、踝的位置。迈步时，支撑腿需要帮助身体保持平衡。",.32f,Vec3(.116f,.915f,0f)),
        GalleryModelSpec("anybotics_anymal_c","ANYmal 四足",R.drawable.pc_anybotics_anymal_c,"对比 Go2 的腿长和机身。跨越障碍时，关节活动范围和腿长同样重要。",.54f,Vec3(0f,.446f,0f)),
        GalleryModelSpec("gripper","双指夹爪",R.drawable.pc_gripper,"慢放开合过程，看看蓝色连杆怎样让两根夹指保持平行。",2.62f,Vec3(0f,.086f,0f),-27f),
    )
    val engine = GalleryModelSpec("v8","V8 发动机",0,"橙色活塞推动蓝色连杆，带动曲轴旋转。试着单步观察两个活塞的高度。",.75f,Vec3(0f,.025f,0f),-52f)
    fun spec(id: String) = if(id==engine.id) engine else specs.first { it.id == id }
}
