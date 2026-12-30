package com.aerostrike.sim.engine.gl

import android.opengl.GLES30
import com.aerostrike.sim.core.world.BiomeWorld
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.cos
import kotlin.math.sin

class GlMesh(
    val vao: Int,
    val vbo: Int,
    val ebo: Int,
    val indexCount: Int,
    val drawMode: Int = GLES30.GL_TRIANGLES
) {
    fun draw() {
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(drawMode, indexCount, GLES30.GL_UNSIGNED_INT, 0)
    }

    fun release() {
        GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        GLES30.glDeleteBuffers(2, intArrayOf(vbo, ebo), 0)
    }
}

/**
 * Procedural GLES 3.0 mesh generator with interleaved (pos.xyz, normal.xyz, uv.xy) for PBR lit shader.
 */
object MeshBuilder {

    fun createPosNormUvMesh(vertices: FloatArray, indices: IntArray): GlMesh =
        AssetGlLoader.createPosNormUvMesh(vertices, indices)

    fun createPosNormMesh(vertices: FloatArray, indices: IntArray): GlMesh {
        // Terrain uses (pos.xyz, normal.xyz) 24-byte stride directly (no UV attribute needed; world-space UV in shader).
        val vaos = IntArray(1)
        val bufs = IntArray(2)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(2, bufs, 0)
        GLES30.glBindVertexArray(vaos[0])
        val vb: FloatBuffer = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(vertices)
        vb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, vb, GLES30.GL_STATIC_DRAW)
        val ib: IntBuffer = ByteBuffer.allocateDirect(indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().put(indices)
        ib.position(0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 4, ib, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glBindVertexArray(0)
        return GlMesh(vaos[0], bufs[0], bufs[1], indices.size)
    }

    fun createPosOnlyMesh(vertices: FloatArray, indices: IntArray): GlMesh {
        val vaos = IntArray(1)
        val bufs = IntArray(2)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(2, bufs, 0)
        GLES30.glBindVertexArray(vaos[0])
        val vb = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(vertices)
        vb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, vb, GLES30.GL_STATIC_DRAW)
        val ib = ByteBuffer.allocateDirect(indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().put(indices)
        ib.position(0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 4, ib, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glBindVertexArray(0)
        return GlMesh(vaos[0], bufs[0], bufs[1], indices.size)
    }

    fun buildTerrain(world: BiomeWorld, gridRes: Int = 116): GlMesh {
        val size = world.halfSizeM * 2f
        val step = size / gridRes
        val verts = FloatArray((gridRes + 1) * (gridRes + 1) * 6)
        var vi = 0
        for (gz in 0..gridRes) {
            val z = -world.halfSizeM + gz * step
            for (gx in 0..gridRes) {
                val x = -world.halfSizeM + gx * step
                val y = world.heightAt(x, z)
                val n = world.surfaceNormal(x, z, step * 0.52f)
                verts[vi++] = x; verts[vi++] = y; verts[vi++] = z
                verts[vi++] = n.x; verts[vi++] = n.y; verts[vi++] = n.z
            }
        }
        val indices = IntArray(gridRes * gridRes * 6)
        var ii = 0; val row = gridRes + 1
        for (gz in 0 until gridRes) for (gx in 0 until gridRes) {
            val a = gz * row + gx; val b = a + 1; val c = a + row; val d = c + 1
            indices[ii++] = a; indices[ii++] = c; indices[ii++] = b
            indices[ii++] = b; indices[ii++] = c; indices[ii++] = d
        }
        return createPosNormMesh(verts, indices)
    }

    fun buildWaterPlane(halfSize: Float = 1350f, gridRes: Int = 96): GlMesh {
        val step = (halfSize * 2f) / gridRes
        val verts = FloatArray((gridRes + 1) * (gridRes + 1) * 3)
        var vi = 0
        for (gz in 0..gridRes) {
            val z = -halfSize + gz * step
            for (gx in 0..gridRes) {
                verts[vi++] = -halfSize + gx * step; verts[vi++] = 0f; verts[vi++] = z
            }
        }
        val indices = IntArray(gridRes * gridRes * 6)
        var ii = 0; val row = gridRes + 1
        for (gz in 0 until gridRes) for (gx in 0 until gridRes) {
            val a = gz * row + gx; val b = a + 1; val c = a + row; val d = c + 1
            indices[ii++] = a; indices[ii++] = c; indices[ii++] = b
            indices[ii++] = b; indices[ii++] = c; indices[ii++] = d
        }
        return createPosOnlyMesh(verts, indices)
    }

    fun buildUnitCube(originBottom: Boolean = false): GlMesh {
        val y0 = if (originBottom) 0f else -0.5f
        val y1 = if (originBottom) 1f else 0.5f
        val v = floatArrayOf(
            // Front (+Z)
            -0.5f, y0,  0.5f,  0f, 0f, 1f, 0f, 1f,   0.5f, y0,  0.5f,  0f, 0f, 1f, 1f, 1f,
             0.5f, y1,  0.5f,  0f, 0f, 1f, 1f, 0f,  -0.5f, y1,  0.5f,  0f, 0f, 1f, 0f, 0f,
            // Back (-Z)
             0.5f, y0, -0.5f,  0f, 0f,-1f, 0f, 1f,  -0.5f, y0, -0.5f,  0f, 0f,-1f, 1f, 1f,
            -0.5f, y1, -0.5f,  0f, 0f,-1f, 1f, 0f,   0.5f, y1, -0.5f,  0f, 0f,-1f, 0f, 0f,
            // Right (+X)
             0.5f, y0,  0.5f,  1f, 0f, 0f, 0f, 1f,   0.5f, y0, -0.5f,  1f, 0f, 0f, 1f, 1f,
             0.5f, y1, -0.5f,  1f, 0f, 0f, 1f, 0f,   0.5f, y1,  0.5f,  1f, 0f, 0f, 0f, 0f,
            // Left (-X)
            -0.5f, y0, -0.5f, -1f, 0f, 0f, 0f, 1f,  -0.5f, y0,  0.5f, -1f, 0f, 0f, 1f, 1f,
            -0.5f, y1,  0.5f, -1f, 0f, 0f, 1f, 0f,  -0.5f, y1, -0.5f, -1f, 0f, 0f, 0f, 0f,
            // Top (+Y)
            -0.5f, y1,  0.5f,  0f, 1f, 0f, 0f, 1f,   0.5f, y1,  0.5f,  0f, 1f, 0f, 1f, 1f,
             0.5f, y1, -0.5f,  0f, 1f, 0f, 1f, 0f,  -0.5f, y1, -0.5f,  0f, 1f, 0f, 0f, 0f,
            // Bottom (-Y)
            -0.5f, y0, -0.5f,  0f,-1f, 0f, 0f, 1f,   0.5f, y0, -0.5f,  0f,-1f, 0f, 1f, 1f,
             0.5f, y0,  0.5f,  0f,-1f, 0f, 1f, 0f,  -0.5f, y0,  0.5f,  0f,-1f, 0f, 0f, 0f
        )
        val idx = IntArray(36)
        var k = 0
        for (f in 0..5) {
            val b = f * 4
            idx[k++] = b; idx[k++] = b + 1; idx[k++] = b + 2
            idx[k++] = b; idx[k++] = b + 2; idx[k++] = b + 3
        }
        return createPosNormUvMesh(v, idx)
    }

    fun buildCylinder(segments: Int = 14, originBottom: Boolean = true): GlMesh {
        val y0 = if (originBottom) 0f else -0.5f
        val y1 = if (originBottom) 1f else 0.5f
        val verts = ArrayList<Float>()
        val idx = ArrayList<Int>()
        for (i in 0..segments) {
            val u = i.toFloat() / segments
            val a = u * Math.PI.toFloat() * 2f
            val cx = cos(a); val cz = sin(a)
            verts.addAll(listOf(cx * 0.5f, y0, cz * 0.5f, cx, 0f, cz, u, 1f))
            verts.addAll(listOf(cx * 0.5f, y1, cz * 0.5f, cx, 0f, cz, u, 0f))
        }
        for (i in 0 until segments) {
            val b = i * 2
            idx.addAll(listOf(b, b + 1, b + 2, b + 2, b + 1, b + 3))
        }
        val topCenter = verts.size / 8
        verts.addAll(listOf(0f, y1, 0f, 0f, 1f, 0f, 0.5f, 0.5f))
        for (i in 0..segments) {
            val a = i.toFloat() / segments * Math.PI.toFloat() * 2f
            verts.addAll(listOf(cos(a) * 0.5f, y1, sin(a) * 0.5f, 0f, 1f, 0f, cos(a) * 0.5f + 0.5f, sin(a) * 0.5f + 0.5f))
        }
        for (i in 0 until segments) idx.addAll(listOf(topCenter, topCenter + i + 2, topCenter + i + 1))
        val botCenter = verts.size / 8
        verts.addAll(listOf(0f, y0, 0f, 0f, -1f, 0f, 0.5f, 0.5f))
        for (i in 0..segments) {
            val a = i.toFloat() / segments * Math.PI.toFloat() * 2f
            verts.addAll(listOf(cos(a) * 0.5f, y0, sin(a) * 0.5f, 0f, -1f, 0f, cos(a) * 0.5f + 0.5f, sin(a) * 0.5f + 0.5f))
        }
        for (i in 0 until segments) idx.addAll(listOf(botCenter, botCenter + i + 1, botCenter + i + 2))
        return createPosNormUvMesh(verts.toFloatArray(), idx.toIntArray())
    }

    fun buildCone(segments: Int = 10): GlMesh {
        val verts = ArrayList<Float>()
        val idx = ArrayList<Int>()
        for (i in 0 until segments) {
            val a0 = i.toFloat() / segments * Math.PI.toFloat() * 2f
            val a1 = (i + 1).toFloat() / segments * Math.PI.toFloat() * 2f
            val am = (a0 + a1) * 0.5f
            val nx = cos(am) * 0.89f; val nz = sin(am) * 0.89f; val ny = 0.45f
            val b = verts.size / 8
            verts.addAll(listOf(0f, 1f, 0f, nx, ny, nz, 0.5f, 0f))
            verts.addAll(listOf(cos(a0) * 0.5f, 0f, sin(a0) * 0.5f, nx, ny, nz, 0f, 1f))
            verts.addAll(listOf(cos(a1) * 0.5f, 0f, sin(a1) * 0.5f, nx, ny, nz, 1f, 1f))
            idx.addAll(listOf(b, b + 2, b + 1))
        }
        return createPosNormUvMesh(verts.toFloatArray(), idx.toIntArray())
    }

    fun buildGateRing(majorR: Float = 1f, minorR: Float = 0.085f, segs: Int = 24, sides: Int = 8): GlMesh {
        val verts = ArrayList<Float>()
        val idx = ArrayList<Int>()
        for (i in 0..segs) {
            val u = i.toFloat() / segs * Math.PI.toFloat() * 2f
            val cu = cos(u); val su = sin(u)
            for (j in 0..sides) {
                val v = j.toFloat() / sides * Math.PI.toFloat() * 2f
                val cv = cos(v); val sv = sin(v)
                val r = majorR + minorR * cv
                verts.addAll(listOf(r * cu, r * su, minorR * sv, cu * cv, su * cv, sv, i.toFloat() / segs, j.toFloat() / sides))
            }
        }
        val stride = sides + 1
        for (i in 0 until segs) for (j in 0 until sides) {
            val a = i * stride + j; val b = a + stride; val c = b + 1; val d = a + 1
            idx.addAll(listOf(a, b, d, b, c, d))
        }
        return createPosNormUvMesh(verts.toFloatArray(), idx.toIntArray())
    }

    fun buildOctahedron(): GlMesh {
        val v = floatArrayOf(
            0f, 1f, 0f, 0f, 1f, 0f, 0.5f, 0f,
            1f, 0f, 0f, 1f, 0f, 0f, 1f, 0.5f,
            0f, 0f, 1f, 0f, 0f, 1f, 0.5f, 1f,
           -1f, 0f, 0f,-1f, 0f, 0f, 0f, 0.5f,
            0f, 0f,-1f, 0f, 0f,-1f, 0.5f, 0f,
            0f,-1f, 0f, 0f,-1f, 0f, 0.5f, 1f
        )
        val idx = intArrayOf(
            0, 2, 1, 0, 3, 2, 0, 4, 3, 0, 1, 4,
            5, 1, 2, 5, 2, 3, 5, 3, 4, 5, 4, 1
        )
        return createPosNormUvMesh(v, idx)
    }

    fun buildSkyCube(): GlMesh {
        val v = floatArrayOf(
            -1f, -1f, -1f, 1f, -1f, -1f, 1f, 1f, -1f, -1f, 1f, -1f,
            -1f, -1f,  1f, 1f, -1f,  1f, 1f, 1f,  1f, -1f, 1f,  1f
        )
        val idx = intArrayOf(
            0, 2, 1, 0, 3, 2, 4, 5, 6, 4, 6, 7, 0, 4, 7, 0, 7, 3,
            1, 2, 6, 1, 6, 5, 3, 7, 6, 3, 6, 2, 0, 1, 5, 0, 5, 4
        )
        return createPosOnlyMesh(v, idx)
    }

    fun buildFullscreenQuadVao(): Int {
        val vaos = IntArray(1); val vbos = IntArray(1)
        val data = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        GLES30.glGenVertexArrays(1, vaos, 0); GLES30.glGenBuffers(1, vbos, 0)
        GLES30.glBindVertexArray(vaos[0])
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(data)
        fb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glBindVertexArray(0)
        return vaos[0]
    }
}
