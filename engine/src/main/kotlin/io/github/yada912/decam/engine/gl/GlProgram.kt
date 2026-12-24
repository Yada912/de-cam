package io.github.yada912.decam.engine.gl

import android.opengl.GLES30
import android.opengl.GLES31

internal class GlException(message: String) : RuntimeException(message)

internal class GlProgram private constructor(val id: Int) {
    private val locations = HashMap<String, Int>()

    fun use() = GLES30.glUseProgram(id)

    fun uniform(name: String): Int = locations.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }

    fun release() = GLES30.glDeleteProgram(id)

    companion object {
        fun render(vertex: String, fragment: String) = link(GLES30.GL_VERTEX_SHADER to vertex, GLES30.GL_FRAGMENT_SHADER to fragment)

        fun compute(source: String) = link(GLES31.GL_COMPUTE_SHADER to source)

        private fun link(vararg stages: Pair<Int, String>): GlProgram {
            val program = GLES30.glCreateProgram()
            val shaders = stages.map { (type, source) ->
                val shader = GLES30.glCreateShader(type)
                GLES30.glShaderSource(shader, source.trimIndent().trimStart())
                GLES30.glCompileShader(shader)
                val ok = IntArray(1)
                GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) {
                    val log = GLES30.glGetShaderInfoLog(shader)
                    GLES30.glDeleteShader(shader)
                    GLES30.glDeleteProgram(program)
                    throw GlException("Shader failed: $log")
                }
                GLES30.glAttachShader(program, shader)
                shader
            }
            GLES30.glLinkProgram(program)
            shaders.forEach { GLES30.glDeleteShader(it) }
            val ok = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                throw GlException("Link failed: $log")
            }
            return GlProgram(program)
        }
    }
}
