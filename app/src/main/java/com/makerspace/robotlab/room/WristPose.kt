package com.makerspace.robotlab.room

import com.makerspace.robotlab.robot.*

data class WristPose(val wrist:Vec3,val rotation:Quat4,val closed:Float)

private fun Vec3.cross(v:Vec3)=Vec3(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x)

// The palm defines a stable frame even when the finger tips curl.
fun wristPose(w:Vec3,middle:Vec3,index:Vec3,little:Vec3,thumbTip:Vec3,indexTip:Vec3):WristPose? {
    val axis=middle-w
    val width=(index-little).length()
    val gap=(thumbTip-indexTip).length()
    if(axis.length() !in .025f.. .18f || width !in .018f.. .13f || gap !in 0f.. .25f) return null
    if((thumbTip-w).length() !in .02f.. .29f || (indexTip-w).length() !in .02f.. .29f) return null
    val y=axis*(1f/axis.length())
    val normal=(index-little).cross(y)
    if(normal.length()<.01f) return null
    val z=normal*(1f/normal.length())
    val x=y.cross(z)
    val rotation=Quat4.fromMatrix(Mat4(floatArrayOf(
        x.x,y.x,z.x,0f, x.y,y.y,z.y,0f, x.z,y.z,z.z,0f, 0f,0f,0f,1f)))
    return WristPose(w,rotation,((1.35f-gap/width)/1.1f).coerceIn(0f,1f))
}
