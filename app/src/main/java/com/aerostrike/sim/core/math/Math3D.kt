package com.aerostrike.sim.core.math

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

const val DEG_TO_RAD = (PI / 180.0).toFloat()
const val RAD_TO_DEG = (180.0 / PI).toFloat()

data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun div(s: Float) = Vec3(x / s, y / s, z / s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSq(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSq())
    fun lengthXZ(): Float = sqrt(x * x + z * z)

    fun normalized(): Vec3 {
        val l = length()
        return if (l > 1e-6f) Vec3(x / l, y / l, z / l) else ZERO
    }

    fun lerp(target: Vec3, t: Float): Vec3 = Vec3(
        x + (target.x - x) * t,
        y + (target.y - y) * t,
        z + (target.z - z) * t
    )

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
        val RIGHT = Vec3(1f, 0f, 0f)
    }
}

/**
 * Unit quaternion representing 3D orientation (Right-Handed, Y-up, Forward = -Z).
 */
data class Quat(
    val w: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f
) {
    operator fun times(q: Quat): Quat = Quat(
        w = w * q.w - x * q.x - y * q.y - z * q.z,
        x = w * q.x + x * q.w + y * q.z - z * q.y,
        y = w * q.y - x * q.z + y * q.w + z * q.x,
        z = w * q.z + x * q.y - y * q.x + z * q.w
    )

    fun normalized(): Quat {
        val n = sqrt(w * w + x * x + y * y + z * z)
        return if (n > 1e-6f) Quat(w / n, x / n, y / n, z / n) else IDENTITY
    }

    fun conjugate(): Quat = Quat(w, -x, -y, -z)

    /**
     * Rotate a body-space vector into world space.
     */
    fun rotate(v: Vec3): Vec3 {
        val qx = x; val qy = y; val qz = z; val qw = w
        val ix = qw * v.x + qy * v.z - qz * v.y
        val iy = qw * v.y + qz * v.x - qx * v.z
        val iz = qw * v.z + qx * v.y - qy * v.x
        val iw = -qx * v.x - qy * v.y - qz * v.z
        return Vec3(
            ix * qw + iw * -qx + iy * -qz - iz * -qy,
            iy * qw + iw * -qy + iz * -qx - ix * -qz,
            iz * qw + iw * -qz + ix * -qy - iy * -qx
        )
    }

    /**
     * Integrate quaternion by body-frame angular velocity omega (rad/s) over dt.
     */
    fun integrateBodyOmega(omega: Vec3, dt: Float): Quat {
        val dq = Quat(0f, omega.x, omega.y, omega.z)
        val qDot = this * dq
        return Quat(
            w + 0.5f * qDot.w * dt,
            x + 0.5f * qDot.x * dt,
            y + 0.5f * qDot.y * dt,
            z + 0.5f * qDot.z * dt
        ).normalized()
    }

    /**
     * Extract YXZ Euler angles in radians: (yaw around +Y, pitch around +X, roll around +Z).
     * Positive pitch = nose up; negative roll = right bank.
     */
    fun toYawPitchRoll(): Vec3 {
        // Exact extraction for R = Ry(yaw) * Rx(pitch) * Rz(roll)
        // m[9] = R23 = 2*(y*z - w*x) = -sin(pitch)
        val sinP = (2f * (w * x - y * z)).coerceIn(-1f, 1f)
        val pitch = kotlin.math.asin(sinP)
        // m[8] = R13 = 2*(x*z + w*y), m[10] = R33 = 1 - 2*(x*x + y*y)
        val yaw = atan2(2f * (x * z + w * y), 1f - 2f * (x * x + y * y))
        // m[1] = R21 = 2*(x*y + w*z), m[5] = R22 = 1 - 2*(x*x + z*z)
        val roll = atan2(2f * (x * y + w * z), 1f - 2f * (x * x + z * z))
        return Vec3(yaw, pitch, roll)
    }

    /**
     * Write column-major 4x4 rotation matrix into dst[offset..offset+15].
     */
    fun toMat4(dst: FloatArray, offset: Int = 0) {
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z

        dst[offset + 0] = 1f - 2f * (yy + zz)
        dst[offset + 1] = 2f * (xy + wz)
        dst[offset + 2] = 2f * (xz - wy)
        dst[offset + 3] = 0f

        dst[offset + 4] = 2f * (xy - wz)
        dst[offset + 5] = 1f - 2f * (xx + zz)
        dst[offset + 6] = 2f * (yz + wx)
        dst[offset + 7] = 0f

        dst[offset + 8] = 2f * (xz + wy)
        dst[offset + 9] = 2f * (yz - wx)
        dst[offset + 10] = 1f - 2f * (xx + yy)
        dst[offset + 11] = 0f

        dst[offset + 12] = 0f
        dst[offset + 13] = 0f
        dst[offset + 14] = 0f
        dst[offset + 15] = 1f
    }

    companion object {
        val IDENTITY = Quat(1f, 0f, 0f, 0f)

        fun fromAxisAngle(axis: Vec3, radians: Float): Quat {
            val half = radians * 0.5f
            val s = sin(half)
            val a = axis.normalized()
            return Quat(cos(half), a.x * s, a.y * s, a.z * s).normalized()
        }

        /**
         * Construct from YXZ intrinsic angles (yaw about +Y, then pitch about +X, then roll about +Z).
         */
        fun fromYawPitchRoll(yaw: Float, pitch: Float, roll: Float): Quat {
            val qY = fromAxisAngle(Vec3.UP, yaw)
            val qX = fromAxisAngle(Vec3.RIGHT, pitch)
            val qZ = fromAxisAngle(Vec3(0f, 0f, 1f), roll)
            return (qY * qX * qZ).normalized()
        }
    }
}

/**
 * Pure-Kotlin column-major 4x4 matrix math (no android.opengl.Matrix dependency in sim-core).
 */
object Mat4 {
    fun identity(m: FloatArray) {
        for (i in 0..15) m[i] = 0f
        m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f
    }

    fun multiply(out: FloatArray, a: FloatArray, b: FloatArray) {
        val r = FloatArray(16)
        for (col in 0..3) {
            for (row in 0..3) {
                r[col * 4 + row] =
                    a[0 * 4 + row] * b[col * 4 + 0] +
                    a[1 * 4 + row] * b[col * 4 + 1] +
                    a[2 * 4 + row] * b[col * 4 + 2] +
                    a[3 * 4 + row] * b[col * 4 + 3]
            }
        }
        System.arraycopy(r, 0, out, 0, 16)
    }

    fun perspective(m: FloatArray, fovYDeg: Float, aspect: Float, near: Float, far: Float) {
        val f = 1f / kotlin.math.tan(fovYDeg * DEG_TO_RAD * 0.5f)
        for (i in 0..15) m[i] = 0f
        m[0] = f / aspect
        m[5] = f
        m[10] = (far + near) / (near - far)
        m[11] = -1f
        m[14] = (2f * far * near) / (near - far)
    }

    fun ortho(m: FloatArray, l: Float, r: Float, b: Float, t: Float, n: Float, f: Float) {
        for (i in 0..15) m[i] = 0f
        m[0] = 2f / (r - l)
        m[5] = 2f / (t - b)
        m[10] = -2f / (f - n)
        m[12] = -(r + l) / (r - l)
        m[13] = -(t + b) / (t - b)
        m[14] = -(f + n) / (f - n)
        m[15] = 1f
    }

    fun lookAt(m: FloatArray, eye: Vec3, center: Vec3, up: Vec3) {
        val f = (center - eye).normalized()
        var s = f.cross(up)
        if (s.lengthSq() < 1e-6f) {
            s = f.cross(Vec3(0f, 0f, 1f))
        }
        s = s.normalized()
        val u = s.cross(f)

        m[0] = s.x;  m[4] = s.y;  m[8]  = s.z;  m[12] = -s.dot(eye)
        m[1] = u.x;  m[5] = u.y;  m[9]  = u.z;  m[13] = -u.dot(eye)
        m[2] = -f.x; m[6] = -f.y; m[10] = -f.z; m[14] = f.dot(eye)
        m[3] = 0f;   m[7] = 0f;   m[11] = 0f;   m[15] = 1f
    }

    fun trs(m: FloatArray, pos: Vec3, rot: Quat, scale: Vec3) {
        rot.toMat4(m, 0)
        m[0] *= scale.x; m[1] *= scale.x; m[2] *= scale.x
        m[4] *= scale.y; m[5] *= scale.y; m[6] *= scale.y
        m[8] *= scale.z; m[9] *= scale.z; m[10] *= scale.z
        m[12] = pos.x;   m[13] = pos.y;   m[14] = pos.z; m[15] = 1f
    }

    fun translateScale(m: FloatArray, pos: Vec3, scale: Vec3) {
        for (i in 0..15) m[i] = 0f
        m[0] = scale.x
        m[5] = scale.y
        m[10] = scale.z
        m[12] = pos.x
        m[13] = pos.y
        m[14] = pos.z
        m[15] = 1f
    }

    /**
     * Project world point to normalized screen coordinates [0..1, 0..1] (origin top-left).
     * Returns null if behind camera near plane.
     */
    fun projectToScreen(vp: FloatArray, world: Vec3): Pair<Float, Float>? {
        val cx = vp[0] * world.x + vp[4] * world.y + vp[8] * world.z + vp[12]
        val cy = vp[1] * world.x + vp[5] * world.y + vp[9] * world.z + vp[13]
        val cw = vp[3] * world.x + vp[7] * world.y + vp[11] * world.z + vp[15]
        if (cw <= 0.1f) return null
        val ndcX = cx / cw
        val ndcY = cy / cw
        if (ndcX < -1.5f || ndcX > 1.5f || ndcY < -1.5f || ndcY > 1.5f) return null
        return Pair((ndcX * 0.5f + 0.5f), (0.5f - ndcY * 0.5f))
    }
}

fun clampAngleRad(a: Float): Float {
    var r = a
    val twoPi = (2.0 * PI).toFloat()
    while (r > PI) r -= twoPi
    while (r < -PI) r += twoPi
    return r
}

fun normalizeHeadingDeg(deg: Float): Float {
    var h = deg % 360f
    if (h < 0f) h += 360f
    return h
}
