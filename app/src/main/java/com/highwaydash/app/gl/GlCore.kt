package com.highwaydash.app.gl

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * GLSL 셰이더 프로그램 래퍼. 컴파일/링크 실패는 로그로 남기고 예외를 던진다.
 */
class GlProgram(vertexSrc: String, fragmentSrc: String) {

    val id: Int

    private val uniformCache = HashMap<String, Int>()
    private val attribCache = HashMap<String, Int>()

    init {
        val vs = compile(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, vs)
        GLES20.glAttachShader(id, fs)
        GLES20.glLinkProgram(id)
        val status = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(id)
            GLES20.glDeleteProgram(id)
            throw IllegalStateException("GL program link failed: $log")
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
    }

    fun use() = GLES20.glUseProgram(id)

    fun uniform(name: String): Int =
        uniformCache.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }

    fun attrib(name: String): Int =
        attribCache.getOrPut(name) { GLES20.glGetAttribLocation(id, name) }

    fun release() = GLES20.glDeleteProgram(id)

    private fun compile(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("GL shader compile failed: $log\n$src")
        }
        return shader
    }
}

/** 정점 10개 float: 위치(3) · 법선(3) · 색(3) · 재질 플래그(1). */
object GlFormat {
    const val FLOATS = 10
    const val STRIDE = FLOATS * 4

    const val FLAG_MATTE = 0f
    const val FLAG_ASPHALT = 1f
    const val FLAG_EMISSIVE = 2f
    const val FLAG_BUILDING = 3f
    const val FLAG_GLASS = 4f
    const val FLAG_WATER = 5f
}

/**
 * 정점을 모아 FloatArray로 만든다. 삼각형을 직접 넣거나, 사각형·상자 같은
 * 기본 도형을 손쉽게 붙일 수 있다.
 */
class MeshBuilder(initialFloats: Int = 8192) {

    private var data = FloatArray(initialFloats)
    private var count = 0

    val vertexCount: Int get() = count / GlFormat.FLOATS

    private fun ensure(extra: Int) {
        if (count + extra <= data.size) return
        var size = data.size * 2
        while (size < count + extra) size *= 2
        data = data.copyOf(size)
    }

    fun vertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float,
        flag: Float,
    ) {
        ensure(GlFormat.FLOATS)
        data[count++] = x
        data[count++] = y
        data[count++] = z
        data[count++] = nx
        data[count++] = ny
        data[count++] = nz
        data[count++] = r
        data[count++] = g
        data[count++] = b
        data[count++] = flag
    }

    fun triangle(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float, flag: Float,
    ) {
        vertex(x0, y0, z0, nx, ny, nz, r, g, b, flag)
        vertex(x1, y1, z1, nx, ny, nz, r, g, b, flag)
        vertex(x2, y2, z2, nx, ny, nz, r, g, b, flag)
    }

    /** 반시계(위에서 볼 때) 순서의 사각형. */
    fun quad(
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float, flag: Float,
    ) {
        triangle(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], p2[0], p2[1], p2[2], nx, ny, nz, r, g, b, flag)
        triangle(p0[0], p0[1], p0[2], p2[0], p2[1], p2[2], p3[0], p3[1], p3[2], nx, ny, nz, r, g, b, flag)
    }

    /** 중심·크기로 축 정렬 상자. */
    fun box(
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, flag: Float = GlFormat.FLAG_MATTE,
    ) {
        val hx = sx / 2f
        val hy = sy / 2f
        val hz = sz / 2f
        // 위
        quad(
            floatArrayOf(cx - hx, cy + hy, cz - hz), floatArrayOf(cx + hx, cy + hy, cz - hz),
            floatArrayOf(cx + hx, cy + hy, cz + hz), floatArrayOf(cx - hx, cy + hy, cz + hz),
            0f, 1f, 0f, r, g, b, flag,
        )
        // 아래
        quad(
            floatArrayOf(cx - hx, cy - hy, cz + hz), floatArrayOf(cx + hx, cy - hy, cz + hz),
            floatArrayOf(cx + hx, cy - hy, cz - hz), floatArrayOf(cx - hx, cy - hy, cz - hz),
            0f, -1f, 0f, r * 0.7f, g * 0.7f, b * 0.7f, flag,
        )
        // 앞(+z)
        quad(
            floatArrayOf(cx - hx, cy - hy, cz + hz), floatArrayOf(cx + hx, cy - hy, cz + hz),
            floatArrayOf(cx + hx, cy + hy, cz + hz), floatArrayOf(cx - hx, cy + hy, cz + hz),
            0f, 0f, 1f, r, g, b, flag,
        )
        // 뒤
        quad(
            floatArrayOf(cx + hx, cy - hy, cz - hz), floatArrayOf(cx - hx, cy - hy, cz - hz),
            floatArrayOf(cx - hx, cy + hy, cz - hz), floatArrayOf(cx + hx, cy + hy, cz - hz),
            0f, 0f, -1f, r, g, b, flag,
        )
        // 오른쪽
        quad(
            floatArrayOf(cx + hx, cy - hy, cz + hz), floatArrayOf(cx + hx, cy - hy, cz - hz),
            floatArrayOf(cx + hx, cy + hy, cz - hz), floatArrayOf(cx + hx, cy + hy, cz + hz),
            1f, 0f, 0f, r, g, b, flag,
        )
        // 왼쪽
        quad(
            floatArrayOf(cx - hx, cy - hy, cz - hz), floatArrayOf(cx - hx, cy - hy, cz + hz),
            floatArrayOf(cx - hx, cy + hy, cz + hz), floatArrayOf(cx - hx, cy + hy, cz - hz),
            -1f, 0f, 0f, r, g, b, flag,
        )
    }

    fun build(): FloatArray = data.copyOf(count)

    fun isEmpty(): Boolean = count == 0
}

/** GPU 정점 버퍼 하나. */
class GlMesh(private val vertices: FloatArray) {

    private var vbo = 0
    val vertexCount: Int = vertices.size / GlFormat.FLOATS

    fun upload() {
        if (vbo == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            vbo = ids[0]
        }
        val buffer: FloatBuffer = ByteBuffer
            .allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertices)
        buffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices.size * 4, buffer, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun draw(program: GlProgram) {
        if (vbo == 0 || vertexCount == 0) return
        val aPos = program.attrib("aPos")
        val aNormal = program.attrib("aNormal")
        val aColor = program.attrib("aColor")
        val aFlag = program.attrib("aFlag")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        bind(aPos, 3, 0)
        bind(aNormal, 3, 3)
        bind(aColor, 3, 6)
        bind(aFlag, 1, 9)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNormal)
        GLES20.glDisableVertexAttribArray(aColor)
        GLES20.glDisableVertexAttribArray(aFlag)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun bind(location: Int, size: Int, offsetFloats: Int) {
        if (location < 0) return
        GLES20.glEnableVertexAttribArray(location)
        GLES20.glVertexAttribPointer(
            location, size, GLES20.GL_FLOAT, false, GlFormat.STRIDE, offsetFloats * 4,
        )
    }

    fun release() {
        if (vbo != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(vbo), 0)
            vbo = 0
        }
    }
}

/** 가산 혼합용(빛무리·스피드 라인) 정점: 위치(3) · 색+알파(4). */
class GlowBuilder(initialFloats: Int = 1024) {
    private var data = FloatArray(initialFloats)
    private var count = 0

    fun triangle(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        add(x0, y0, z0, r, g, b, a)
        add(x1, y1, z1, r, g, b, a)
        add(x2, y2, z2, r, g, b, a)
    }

    fun quad(
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        triangle(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], p2[0], p2[1], p2[2], r, g, b, a)
        triangle(p0[0], p0[1], p0[2], p2[0], p2[1], p2[2], p3[0], p3[1], p3[2], r, g, b, a)
    }

    private fun add(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float) {
        if (count + 7 > data.size) data = data.copyOf(data.size * 2)
        data[count++] = x
        data[count++] = y
        data[count++] = z
        data[count++] = r
        data[count++] = g
        data[count++] = b
        data[count++] = a
    }

    fun build(): FloatArray = data.copyOf(count)
}

/** 가산 혼합 정점 버퍼. */
class GlowMesh(private val vertices: FloatArray) {
    private var vbo = 0
    val vertexCount: Int = vertices.size / 7

    fun upload() {
        if (vbo == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            vbo = ids[0]
        }
        val buffer: FloatBuffer = ByteBuffer
            .allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertices)
        buffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices.size * 4, buffer, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun draw(program: GlProgram) {
        if (vbo == 0 || vertexCount == 0) return
        val aPos = program.attrib("aPos")
        val aColor = program.attrib("aColor")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        if (aPos >= 0) {
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 28, 0)
        }
        if (aColor >= 0) {
            GLES20.glEnableVertexAttribArray(aColor)
            GLES20.glVertexAttribPointer(aColor, 4, GLES20.GL_FLOAT, false, 28, 12)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        if (aPos >= 0) GLES20.glDisableVertexAttribArray(aPos)
        if (aColor >= 0) GLES20.glDisableVertexAttribArray(aColor)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun release() {
        if (vbo != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(vbo), 0)
            vbo = 0
        }
    }
}

/** 화면을 채우는 하늘 셰이더용 정점: NDC 위치(2) + 높이 비율(1). */
class SkyMesh {
    private var vbo = 0

    fun upload() {
        // 화면을 덮는 큰 삼각형 하나 (클리핑으로 잘림)
        val v = floatArrayOf(
            -1f, -1f, 0f,
            3f, -1f, 0f,
            -1f, 3f, 0f,
        )
        if (vbo == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            vbo = ids[0]
        }
        val buffer: FloatBuffer = ByteBuffer
            .allocateDirect(v.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(v)
        buffer.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, v.size * 4, buffer, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun draw(program: GlProgram) {
        if (vbo == 0) return
        val aPos = program.attrib("aPos")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 12, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun release() {
        if (vbo != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(vbo), 0)
            vbo = 0
        }
    }
}
