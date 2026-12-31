package com.aerostrike.sim.engine.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class PbrAsset(
    val mesh: GlMesh,
    val texDiff: Int,
    val texNorm: Int,
    val texOrm: Int
)

/**
 * Memory-safe asset loader for compact binary .a3m PBR meshes, mipmapped anisotropic
 * textures (with RGB_565 option for roughness/ORM maps and OOM downsample fallback),
 * streaming buffer reuse, and explicit GPU texture deletion.
 */
object AssetGlLoader {
    private var maxAniso: Float = -1f
    // Reused on GL thread during sequential .a3m loading -> cuts transient heap spikes ~3x
    private var scratchBuf = ByteArray(16 * 1024)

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

    private fun decodeSafe(
        context: Context,
        assetPath: String,
        preferRgb565: Boolean,
        sampleSize: Int
    ): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = sampleSize
            inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            inMutable = false
        }
        return try {
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (_: OutOfMemoryError) {
            if (sampleSize < 4) {
                System.gc()
                decodeSafe(context, assetPath, preferRgb565 = true, sampleSize = sampleSize * 2)
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    fun loadTexture(
        context: Context,
        assetPath: String,
        repeat: Boolean = true,
        preferRgb565: Boolean = false
    ): Int {
        val bmp = decodeSafe(context, assetPath, preferRgb565, sampleSize = 1) ?: return 0
        return try {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val tex = ids[0]
            if (tex == 0) return 0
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
            tex
        } catch (_: Throwable) {
            0
        } finally {
            bmp.recycle()
        }
    }

    fun loadEquirectSky(context: Context, assetPath: String, lowMemory: Boolean = false): Int {
        val sample = if (lowMemory) 2 else 1
        val bmp = decodeSafe(context, assetPath, preferRgb565 = lowMemory, sampleSize = sample) ?: return 0
        return try {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val tex = ids[0]
            if (tex == 0) return 0
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            tex
        } catch (_: Throwable) {
            0
        } finally {
            bmp.recycle()
        }
    }

    fun deleteTexture(texId: Int) {
        if (texId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(texId), 0)
        }
    }

    fun loadPbrModel(context: Context, name: String): PbrAsset =
        loadPbrModelShared(context, name, name)

    fun loadPbrModelShared(context: Context, meshName: String, texName: String): PbrAsset {
        val mesh = loadA3mMesh(context, "models/$meshName.a3m")
        val d = loadTexture(context, "textures/m_${texName}_d.jpg", repeat = true, preferRgb565 = false)
        val n = loadTexture(context, "textures/m_${texName}_n.jpg", repeat = true, preferRgb565 = false)
        // ORM (AO / Roughness / Metallic) is opaque linear data -> RGB_565 cuts decode & upload memory 50%!
        val orm = loadTexture(context, "textures/m_${texName}_orm.jpg", repeat = true, preferRgb565 = true)
        return PbrAsset(mesh, d, n, orm)
    }

    private fun readFullyIntoDirect(stream: InputStream, dst: ByteBuffer, totalBytes: Int) {
        var remaining = totalBytes
        dst.position(0)
        while (remaining > 0) {
            val want = if (remaining < scratchBuf.size) remaining else scratchBuf.size
            val got = stream.read(scratchBuf, 0, want)
            if (got <= 0) break
            dst.put(scratchBuf, 0, got)
            remaining -= got
        }
        dst.position(0)
    }

    /**
     * Streams compact little-endian .a3m binary mesh directly into native direct buffers
     * without allocating a duplicate full-file ByteArray on the Java heap.
     */
    fun loadA3mMesh(context: Context, assetPath: String): GlMesh {
        val header = ByteArray(12)
        val vertCount: Int
        val idxCount: Int
        val vDirect: ByteBuffer
        val iDirect: ByteBuffer

        context.assets.open(assetPath).use { input ->
            var off = 0
            while (off < 12) {
                val n = input.read(header, off, 12 - off)
                require(n > 0) { "Truncated A3M header in $assetPath" }
                off += n
            }
            val hb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val m0 = hb.get().toInt().toChar()
            val m1 = hb.get().toInt().toChar()
            val m2 = hb.get().toInt().toChar()
            val m3 = hb.get().toInt().toChar()
            require("$m0$m1$m2$m3" == "A3M1") { "Invalid A3M header in $assetPath" }
            vertCount = hb.int
            idxCount = hb.int

            val vertBytes = vertCount * 32
            val idxBytes = idxCount * 4
            vDirect = ByteBuffer.allocateDirect(vertBytes).order(ByteOrder.nativeOrder())
            readFullyIntoDirect(input, vDirect, vertBytes)
            iDirect = ByteBuffer.allocateDirect(idxBytes).order(ByteOrder.nativeOrder())
            readFullyIntoDirect(input, iDirect, idxBytes)
        }

        val vertBytes = vertCount * 32
        val idxBytes = idxCount * 4
        val vaos = IntArray(1)
        val bufs = IntArray(2)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(2, bufs, 0)
        GLES30.glBindVertexArray(vaos[0])

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertBytes, vDirect, GLES30.GL_STATIC_DRAW)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idxBytes, iDirect, GLES30.GL_STATIC_DRAW)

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
