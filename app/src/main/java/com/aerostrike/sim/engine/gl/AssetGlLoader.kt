package com.aerostrike.sim.engine.gl

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Loads packed PBR textures/sprites and Wavefront .obj multi-part meshes from assets/.
 */
object AssetGlLoader {

    fun loadTexture(context: Context, assetPath: String, repeat: Boolean = true, srgb: Boolean = false): Int {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val bmp = context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return 0
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val tex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        bmp.recycle()
        return tex
    }

    /**
     * Load Wavefront .obj with (pos.xyz, normal.xyz, uv.xy) interleaved 32-byte vertex format.
     */
    fun loadObjMesh(context: Context, assetPath: String): GlMesh {
        val pos = ArrayList<Float>()
        val uvs = ArrayList<Float>()
        val nrm = ArrayList<Float>()
        val outVerts = ArrayList<Float>()
        val outIdx = ArrayList<Int>()
        val cache = HashMap<String, Int>()

        context.assets.open(assetPath).use { stream ->
            BufferedReader(InputStreamReader(stream)).forEachLine { lineRaw ->
                val line = lineRaw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEachLine
                when {
                    line.startsWith("v ") -> {
                        val p = line.split(Regex("\\s+"))
                        pos.add(p[1].toFloat()); pos.add(p[2].toFloat()); pos.add(p[3].toFloat())
                    }
                    line.startsWith("vt ") -> {
                        val p = line.split(Regex("\\s+"))
                        uvs.add(p[1].toFloat()); uvs.add(1f - p[2].toFloat())
                    }
                    line.startsWith("vn ") -> {
                        val p = line.split(Regex("\\s+"))
                        nrm.add(p[1].toFloat()); nrm.add(p[2].toFloat()); nrm.add(p[3].toFloat())
                    }
                    line.startsWith("f ") -> {
                        val tokens = line.split(Regex("\\s+"))
                        if (tokens.size < 4) return@forEachLine
                        val faceVerts = IntArray(tokens.size - 1)
                        for (i in 1 until tokens.size) {
                            val tok = tokens[i]
                            faceVerts[i - 1] = cache.getOrPut(tok) {
                                val parts = tok.split("/")
                                val vi = (parts[0].toInt() - 1) * 3
                                val ti = if (parts.size > 1 && parts[1].isNotEmpty()) (parts[1].toInt() - 1) * 2 else -1
                                val ni = if (parts.size > 2 && parts[2].isNotEmpty()) (parts[2].toInt() - 1) * 3 else -1
                                val idx = outVerts.size / 8
                                outVerts.add(pos[vi]); outVerts.add(pos[vi + 1]); outVerts.add(pos[vi + 2])
                                if (ni >= 0) {
                                    outVerts.add(nrm[ni]); outVerts.add(nrm[ni + 1]); outVerts.add(nrm[ni + 2])
                                } else {
                                    outVerts.add(0f); outVerts.add(1f); outVerts.add(0f)
                                }
                                if (ti >= 0) {
                                    outVerts.add(uvs[ti]); outVerts.add(uvs[ti + 1])
                                } else {
                                    outVerts.add(0f); outVerts.add(0f)
                                }
                                idx
                            }
                        }
                        // Triangulate fan cleanly
                        for (i in 1 until faceVerts.size - 1) {
                            outIdx.add(faceVerts[0])
                            outIdx.add(faceVerts[i])
                            outIdx.add(faceVerts[i + 1])
                        }
                    }
                }
            }
        }
        return createPosNormUvMesh(outVerts.toFloatArray(), outIdx.toIntArray())
    }

    fun createPosNormUvMesh(vertices: FloatArray, indices: IntArray): GlMesh {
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

        // Stride = 32 bytes: pos(0), norm(12), uv(24)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 32, 24)
        GLES30.glBindVertexArray(0)
        return GlMesh(vaos[0], bufs[0], bufs[1], indices.size)
    }
}
