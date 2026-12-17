package com.makerspace.robotlab.robot

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Minimal 3D math used by the robot rig (independent of the SDK so it is unit-testable). */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun length() = sqrt(x * x + y * y + z * z)
}

/** Quaternion (x, y, z, w). */
data class Quat4(val x: Float, val y: Float, val z: Float, val w: Float) {
    fun normalized(): Quat4 {
        val n = sqrt(x * x + y * y + z * z + w * w)
        return if (n < 1e-8f) Quat4(0f, 0f, 0f, 1f) else Quat4(x / n, y / n, z / n, w / n)
    }

    operator fun times(o: Quat4): Quat4 {
        val ax = x
        val ay = y
        val az = z
        val aw = w
        val bx = o.x
        val by = o.y
        val bz = o.z
        val bw = o.w
        return Quat4(
            aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
            aw * bw - ax * bx - ay * by - az * bz,
        )
    }

    fun conjugate() = Quat4(-x, -y, -z, w)

    fun rotate(v: Vec3): Vec3 {
        val q = normalized()
        val ux = q.x
        val uy = q.y
        val uz = q.z
        val dot = ux * v.x + uy * v.y + uz * v.z
        val cx = uy * v.z - uz * v.y
        val cy = uz * v.x - ux * v.z
        val cz = ux * v.y - uy * v.x
        return Vec3(
            v.x * (2f * q.w * q.w - 1f) + 2f * (dot * ux + q.w * cx),
            v.y * (2f * q.w * q.w - 1f) + 2f * (dot * uy + q.w * cy),
            v.z * (2f * q.w * q.w - 1f) + 2f * (dot * uz + q.w * cz),
        )
    }

    companion object {
        val IDENTITY = Quat4(0f, 0f, 0f, 1f)

        fun fromAxisAngle(axis: Vec3, angleRad: Float): Quat4 {
            val len = axis.length()
            if (len < 1e-8f) return IDENTITY
            val ax = axis.x / len
            val ay = axis.y / len
            val az = axis.z / len
            val half = angleRad * 0.5f
            val s = sin(half)
            return Quat4(ax * s, ay * s, az * s, cos(half))
        }

        fun slerp(a: Quat4, b: Quat4, t: Float): Quat4 {
            var bx = b.x
            var by = b.y
            var bz = b.z
            var bw = b.w
            var dot = a.x * bx + a.y * by + a.z * bz + a.w * bw
            if (dot < 0f) {
                bx = -bx
                by = -by
                bz = -bz
                bw = -bw
                dot = -dot
            }
            if (dot > 0.9995f) {
                return Quat4(a.x + (bx - a.x) * t, a.y + (by - a.y) * t, a.z + (bz - a.z) * t, a.w + (bw - a.w) * t)
                    .normalized()
            }
            val theta = kotlin.math.acos(dot.coerceIn(-1f, 1f))
            val sinTheta = sin(theta)
            val wa = sin((1f - t) * theta) / sinTheta
            val wb = sin(t * theta) / sinTheta
            return Quat4(
                a.x * wa + bx * wb,
                a.y * wa + by * wb,
                a.z * wa + bz * wb,
                a.w * wa + bw * wb,
            ).normalized()
        }

        fun fromMatrix(m: Mat4): Quat4 {
            val m00 = m[0]
            val m01 = m[1]
            val m02 = m[2]
            val m10 = m[4]
            val m11 = m[5]
            val m12 = m[6]
            val m20 = m[8]
            val m21 = m[9]
            val m22 = m[10]
            val trace = m00 + m11 + m22
            return if (trace > 0f) {
                val s = sqrt(trace + 1f) * 2f
                Quat4((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s).normalized()
            } else if (m00 > m11 && m00 > m22) {
                val s = sqrt(max(0f, 1f + m00 - m11 - m22)) * 2f
                Quat4(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s).normalized()
            } else if (m11 > m22) {
                val s = sqrt(max(0f, 1f + m11 - m00 - m22)) * 2f
                Quat4((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s).normalized()
            } else {
                val s = sqrt(max(0f, 1f + m22 - m00 - m11)) * 2f
                Quat4((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s).normalized()
            }
        }
    }
}

/** Row-major 4x4 rigid transform matrix. */
class Mat4(val m: FloatArray = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }) {
    operator fun get(index: Int) = m[index]
    operator fun get(r: Int, c: Int) = m[r * 4 + c]

    fun translation(): Vec3 = Vec3(m[3], m[7], m[11])

    companion object {
        fun identity() = Mat4()

        fun fromPosQuat(p: Vec3, q: Quat4): Mat4 {
            val n = q.normalized()
            val x = n.x
            val y = n.y
            val z = n.z
            val w = n.w
            val r00 = 1f - 2f * (y * y + z * z)
            val r01 = 2f * (x * y - z * w)
            val r02 = 2f * (x * z + y * w)
            val r10 = 2f * (x * y + z * w)
            val r11 = 1f - 2f * (x * x + z * z)
            val r12 = 2f * (y * z - x * w)
            val r20 = 2f * (x * z - y * w)
            val r21 = 2f * (y * z + x * w)
            val r22 = 1f - 2f * (x * x + y * y)
            return Mat4(
                floatArrayOf(
                    r00, r01, r02, p.x,
                    r10, r11, r12, p.y,
                    r20, r21, r22, p.z,
                    0f, 0f, 0f, 1f,
                )
            )
        }

        fun multiply(a: Mat4, b: Mat4): Mat4 {
            val out = FloatArray(16)
            for (r in 0..3) {
                for (c in 0..3) {
                    var s = 0f
                    for (k in 0..3) s += a[r, k] * b[k, c]
                    out[r * 4 + c] = s
                }
            }
            return Mat4(out)
        }

        fun translate(v: Vec3): Mat4 {
            val a = Mat4()
            a.m[3] = v.x
            a.m[7] = v.y
            a.m[11] = v.z
            return a
        }

        /** Inverse of a rigid transform (orthonormal upper-left 3x3, no scale). */
        fun invertRigid(m: Mat4): Mat4 {
            val out = FloatArray(16)
            for (r in 0..2) {
                for (c in 0..2) {
                    out[r * 4 + c] = m[c, r]
                }
            }
            val tx = m[0, 3]
            val ty = m[1, 3]
            val tz = m[2, 3]
            out[3] = -(out[0] * tx + out[1] * ty + out[2] * tz)
            out[7] = -(out[4] * tx + out[5] * ty + out[6] * tz)
            out[11] = -(out[8] * tx + out[9] * ty + out[10] * tz)
            out[15] = 1f
            return Mat4(out)
        }
    }
}

fun smoothStep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

fun lerpV(a: Vec3, b: Vec3, t: Float) = Vec3(lerpF(a.x, b.x, t), lerpF(a.y, b.y, t), lerpF(a.z, b.z, t))

@Suppress("unused")
fun approxEquals(a: Float, b: Float, eps: Float = 1e-3f) = abs(a - b) <= eps
