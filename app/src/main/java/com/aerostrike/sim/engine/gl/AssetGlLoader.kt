package com.aerostrike.sim.engine.gl

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class PbrAsset(
    val mesh: GlMesh,
    val texDiff: Int,
    val texNorm: Int,
    val texOrm: Int
)

/**
 * High-speed asset loader for compact binary .a3m PBR meshes (compiled from CC0 glTF 2.0 GLBs),
 * mipmapped anisotropic textures, and equirectangular skybox panoramas.
 */
object AssetGlLoader {
    private var maxAniso: Float = -1f

    private fun queryAnisotropy(): Float {
        if (maxAniso >= 0f) return maxAniso
        val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        maxAniso = if (exts.contains("GL_EXT_texture_filter_anisotropic")) {
            val buf = FloatArray(1)
            GLES30.glGetFloatv(GLES11Ext.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, buf, 0)
            buf[0].coerceIn(1f, 8f)
        } else 1f
        return maxAniso
    }

    fun loadTexture(context: Context, assetPath: String, repeat: Boolean = true): Int {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val bmp = runCatching {
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull() ?: return 0

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val tex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        val aniso = queryAnisotropy()
        if (aniso > 1f) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GLES11Ext.GL_TEXTURE_MAX_ANISOTROPY_EXT, aniso)
        }
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        bmp.recycle()
        return tex
    }

    fun loadEquirectSky(context: Context, assetPath: String): Int {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        val bmp = runCatching {
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull() ?: return 0

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val tex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        // Repeat horizontally across seam (0..360 deg azimuth), clamp vertically at zenith/nadir!
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        bmp.recycle()
        return tex
    }

    fun loadPbrModel(context: Context, name: String): PbrAsset =
        loadPbrModelShared(context, name, name)

    fun loadPbrModelShared(context: Context, meshName: String, texName: String): PbrAsset {
        val mesh = loadA3mMesh(context, "models/$meshName.a3m")
        val d = loadTexture(context, "textures/m_${texName}_d.jpg", repeat = true)
        val n = loadTexture(context, "textures/m_${texName}_n.jpg", repeat = true)
        val orm = loadTexture(context, "textures/m_${texName}_orm.jpg", repeat = true)
        return PbrAsset(mesh, d, n, orm)
    }

    /**
     * Loads compact little-endian .a3m binary mesh:
     *   magic: "A3M1" (4 bytes)
     *   vertCount: uint32, idxCount: uint32
     *   vertices: vertCount * 8 float32 (pos.xyz, normal.xyz, uv.xy)
     *   indices: idxCount uint32
     */
    fun loadA3mMesh(context: Context, assetPath: String): GlMesh {
        val raw = context.assets.open(assetPath).use { it.readBytes() }
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val m0 = bb.get().toInt().toChar()
        val m1 = bb.get().toInt().toChar()
        val m2 = bb.get().toInt().toChar()
        val m3 = bb.get().toInt().toChar()
        require("$m0$m1$m2$m3" == "A3M1") { "Invalid A3M header in $assetPath" }
        val vertCount = bb.int
        val idxCount = bb.int

        val vertBytes = vertCount * 32
        val idxBytes = idxCount * 4
        val vDirect = ByteBuffer.allocateDirect(vertBytes).order(ByteOrder.nativeOrder())
        vDirect.put(raw, 12, vertBytes)
        vDirect.position(0)

        val iDirect = ByteBuffer.allocateDirect(idxBytes).order(ByteOrder.nativeOrder())
        iDirect.put(raw, 12 + vertBytes, idxBytes)
        iDirect.position(0)

        val vaos = IntArray(1)
        val bufs = IntArray(2)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(2, bufs, 0)
        GLES30.glBindVertexArray(vaos[0])

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertBytes, vDirect, GLES30.GL_STATIC_DRAW)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idxBytes, iDirect, GLES30.GL_STATIC_DRAW)

        // Interleaved 32-byte stride: pos(0), norm(12), uv(24)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 32, 24)
        GLES30.glBindVertexArray(0)
        return GlMesh(vaos[0], bufs[0], bufs[1], idxCount)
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
