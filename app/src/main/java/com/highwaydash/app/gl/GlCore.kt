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

    /** 자동차 도장: 프레넬 림 + 환경 반사 + 클리어코트 하이라이트를 계산한다. */
    const val FLAG_CAR_PAINT = 6f
    /** 타이어·범프 몰딩 같은 무광 고무/플라스틱. */
    const val FLAG_RUBBER = 7f
    /** v0.6.0 차량 접지 그림자: 조명·림라이트를 건너뛰고 알파만으로 어둡게 깐다. */
    const val FLAG_SHADOW = 8f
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

    /** 버퍼를 다시 쓰기 위해 비운다(매 프레임 새로 만드는 대신 돌려 쓸 때). */
    fun reset() {
        count = 0
    }
}

/**
 * 매 프레임 내용이 바뀌는 일반(LIT) 정점 버퍼 — 차량 접지 그림자처럼 프레임마다 위치가
 * 달라지는 메시에 쓴다.
 *
 * v0.6.0: 예전에는 이런 동적 메시를 프레임마다 `GlMesh` 로 새로 만들어
 * `glGenBuffers`/`glBufferData`/`glDeleteBuffers` 를 반복했다(프레임마다 드라이버 버퍼
 * 생성·해제 → 순간 끊김의 원인). 여기서는 VBO 와 CPU 쪽 직접 버퍼를 한 번만 만들고
 * `glBufferSubData` 로 내용만 갱신한다.
 */
class DynamicMesh {
    private var vbo = 0
    private var capacityBytes = 0
    private var buffer: FloatBuffer? = null
    private var vertexCount = 0

    fun update(vertices: FloatArray) {
        vertexCount = vertices.size / GlFormat.FLOATS
        if (vertexCount == 0) return
        val bytes = vertices.size * 4
        var fb = buffer
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ensureVbo())
        if (fb == null || fb.capacity() < vertices.size) {
            fb = ByteBuffer.allocateDirect(bytes)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            buffer = fb
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bytes, null, GLES20.GL_DYNAMIC_DRAW)
            capacityBytes = bytes
        }
        fb.clear()
        fb.put(vertices)
        fb.position(0)
        GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, 0, bytes, fb)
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

    /** 정점 수(테스트·디버깅용). */
    val count: Int get() = vertexCount

    /** 할당한 VBO 크기(바이트). */
    val bytes: Int get() = capacityBytes

    private fun ensureVbo(): Int {
        if (vbo == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            vbo = ids[0]
        }
        return vbo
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
        capacityBytes = 0
        buffer = null
        vertexCount = 0
    }
}

/** GPU 정점 버퍼 하나. */
class GlMesh(internal val vertices: FloatArray) {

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

/** 가산 혼합 빛의 UV 모서리 (-1,-1)~(1,1). */
private val GLOW_UV_MM = floatArrayOf(-1f, -1f)
private val GLOW_UV_PM = floatArrayOf(1f, -1f)
private val GLOW_UV_PP = floatArrayOf(1f, 1f)
private val GLOW_UV_MP = floatArrayOf(-1f, 1f)

/**
 * 가산 혼합용(빛무리·헤드라이트·언더글로우·파티클) 정점:
 * 위치(3) · UV(2) · 색+알파(4) = 9 float (stride 36 bytes).
 *
 * UV 규약: 빛의 중심이 (0,0)이고 |uv| = 1 이 빛의 가장자리다. 프래그먼트 셰이더가
 * `r2 = dot(vUv, vUv)` 로 원형/타원형 감쇠를 계산하므로 사각형 경계가 화면에 남지 않는다.
 * UV 를 (0,0) 으로 넘기면 예전처럼 균일한 반투명 면(스피드 라인·비·눈처럼 얇은 요소)이 된다.
 */
class GlowBuilder(initialFloats: Int = 2048) {

    companion object {
        const val FLOATS = 9
        const val STRIDE = FLOATS * 4
    }

    private var data = FloatArray(initialFloats)
    private var count = 0

    val vertexCount: Int get() = count / FLOATS

    fun vertex(
        x: Float, y: Float, z: Float,
        u: Float, v: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        if (count + FLOATS > data.size) data = data.copyOf(data.size * 2)
        data[count++] = x
        data[count++] = y
        data[count++] = z
        data[count++] = u
        data[count++] = v
        data[count++] = r
        data[count++] = g
        data[count++] = b
        data[count++] = a
    }

    /** UV 를 직접 지정한 삼각형(원뿔광·화염처럼 끝으로 사라져야 하는 빛). */
    fun triangleUv(
        p0: FloatArray, p1: FloatArray, p2: FloatArray,
        uv0: FloatArray, uv1: FloatArray, uv2: FloatArray,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        vertex(p0[0], p0[1], p0[2], uv0[0], uv0[1], r, g, b, a)
        vertex(p1[0], p1[1], p1[2], uv1[0], uv1[1], r, g, b, a)
        vertex(p2[0], p2[1], p2[2], uv2[0], uv2[1], r, g, b, a)
    }

    /** UV 를 직접 지정한 사각형. uv 는 (좌하, 우하, 우상, 좌상) 순서. */
    fun quadUv(
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        uv0: FloatArray, uv1: FloatArray, uv2: FloatArray, uv3: FloatArray,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        triangleUv(p0, p1, p2, uv0, uv1, uv2, r, g, b, a)
        triangleUv(p0, p2, p3, uv0, uv2, uv3, r, g, b, a)
    }

    /** 사각형 네 모서리에 (-1,-1)~(1,1) UV 를 붙여 원형/타원형 빛무리로 만든다. */
    fun radialQuad(
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        r: Float, g: Float, b: Float, a: Float,
    ) = quadUv(p0, p1, p2, p3, GLOW_UV_MM, GLOW_UV_PM, GLOW_UV_PP, GLOW_UV_MP, r, g, b, a)

    /** 균일한(UV 없는) 삼각형 — 얇은 선/입자. */
    fun triangle(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        vertex(x0, y0, z0, 0f, 0f, r, g, b, a)
        vertex(x1, y1, z1, 0f, 0f, r, g, b, a)
        vertex(x2, y2, z2, 0f, 0f, r, g, b, a)
    }

    /** 균일한(UV 없는) 사각형. */
    fun quad(
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        r: Float, g: Float, b: Float, a: Float,
    ) {
        triangle(p0[0], p0[1], p0[2], p1[0], p1[1], p1[2], p2[0], p2[1], p2[2], r, g, b, a)
        triangle(p0[0], p0[1], p0[2], p2[0], p2[1], p2[2], p3[0], p3[1], p3[2], r, g, b, a)
    }

    fun build(): FloatArray = data.copyOf(count)

    /** 버퍼를 비운다(프레임마다 같은 빌더를 돌려 쓸 때). */
    fun reset() {
        count = 0
    }
}

/**
 * 매 프레임 내용이 바뀌는 가산 혼합(빛) 정점 버퍼. [DynamicMesh] 와 같은 이유로
 * VBO·직접 버퍼를 재사용한다(프레임마다 glGenBuffers/glDeleteBuffers 반복 제거).
 */
class DynamicGlowBuffer {
    private var vbo = 0
    private var buffer: FloatBuffer? = null
    private var vertexCount = 0

    fun update(vertices: FloatArray) {
        vertexCount = vertices.size / GlowBuilder.FLOATS
        if (vertexCount == 0) return
        val bytes = vertices.size * 4
        val v = ensureVbo()
        var fb = buffer
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, v)
        if (fb == null || fb.capacity() < vertices.size) {
            fb = ByteBuffer.allocateDirect(bytes)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            buffer = fb
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, bytes, null, GLES20.GL_DYNAMIC_DRAW)
        }
        fb.clear()
        fb.put(vertices)
        fb.position(0)
        GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, 0, bytes, fb)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun draw(program: GlProgram) {
        if (vbo == 0 || vertexCount == 0) return
        val aPos = program.attrib("aPos")
        val aUv = program.attrib("aUv")
        val aColor = program.attrib("aColor")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        if (aPos >= 0) {
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, GlowBuilder.STRIDE, 0)
        }
        if (aUv >= 0) {
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, GlowBuilder.STRIDE, 12)
        }
        if (aColor >= 0) {
            GLES20.glEnableVertexAttribArray(aColor)
            GLES20.glVertexAttribPointer(aColor, 4, GLES20.GL_FLOAT, false, GlowBuilder.STRIDE, 20)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        if (aPos >= 0) GLES20.glDisableVertexAttribArray(aPos)
        if (aUv >= 0) GLES20.glDisableVertexAttribArray(aUv)
        if (aColor >= 0) GLES20.glDisableVertexAttribArray(aColor)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    val count: Int get() = vertexCount

    private fun ensureVbo(): Int {
        if (vbo == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            vbo = ids[0]
        }
        return vbo
    }

    fun release() {
        if (vbo != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(vbo), 0)
            vbo = 0
        }
        buffer = null
        vertexCount = 0
    }
}

/** 가산 혼합 정점 버퍼. */
class GlowMesh(private val vertices: FloatArray) {
    private var vbo = 0
    val vertexCount: Int = vertices.size / GlowBuilder.FLOATS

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
        val aUv = program.attrib("aUv")
        val aColor = program.attrib("aColor")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        if (aPos >= 0) {
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, GlowBuilder.STRIDE, 0)
        }
        if (aUv >= 0) {
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, GlowBuilder.STRIDE, 12)
        }
        if (aColor >= 0) {
            GLES20.glEnableVertexAttribArray(aColor)
            GLES20.glVertexAttribPointer(aColor, 4, GLES20.GL_FLOAT, false, GlowBuilder.STRIDE, 20)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        if (aPos >= 0) GLES20.glDisableVertexAttribArray(aPos)
        if (aUv >= 0) GLES20.glDisableVertexAttribArray(aUv)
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

/**
 * v0.7.0: 텍스처가 있는 안내판용 정점 묶음 — 위치(3) + UV(2) = 5 float (stride 20 bytes).
 * 한 아틀라스 페이지에 들어간 판마다 이 메시 하나를 만들고, 텍스처를 바인딩해 그린다.
 */
class TextMeshBuilder(initialFloats: Int = 1024) {

    companion object {
        const val FLOATS = 5
        const val STRIDE = FLOATS * 4
    }

    private var data = FloatArray(initialFloats)
    private var count = 0

    val vertexCount: Int get() = count / FLOATS

    fun vertex(x: Float, y: Float, z: Float, u: Float, v: Float) {
        if (count + FLOATS > data.size) data = data.copyOf(data.size * 2)
        data[count++] = x
        data[count++] = y
        data[count++] = z
        data[count++] = u
        data[count++] = v
    }

    /** (좌하, 우하, 우상, 좌상) 사각형. uv 는 (u0,vb),(u1,vb),(u1,vt),(u0,vt). */
    fun panel(
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        u0: Float, u1: Float, vTop: Float, vBottom: Float,
    ) {
        vertex(p0[0], p0[1], p0[2], u0, vBottom)
        vertex(p1[0], p1[1], p1[2], u1, vBottom)
        vertex(p2[0], p2[1], p2[2], u1, vTop)
        vertex(p0[0], p0[1], p0[2], u0, vBottom)
        vertex(p2[0], p2[1], p2[2], u1, vTop)
        vertex(p3[0], p3[1], p3[2], u0, vTop)
    }

    fun build(): FloatArray = data.copyOf(count)
}

/** 텍스처 좌표가 있는 정점 버퍼. */
class TextMesh(internal val vertices: FloatArray) {
    private var vbo = 0
    val vertexCount: Int = vertices.size / TextMeshBuilder.FLOATS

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
        val aUv = program.attrib("aUv")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        if (aPos >= 0) {
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, TextMeshBuilder.STRIDE, 0)
        }
        if (aUv >= 0) {
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, TextMeshBuilder.STRIDE, 12)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        if (aPos >= 0) GLES20.glDisableVertexAttribArray(aPos)
        if (aUv >= 0) GLES20.glDisableVertexAttribArray(aUv)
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
