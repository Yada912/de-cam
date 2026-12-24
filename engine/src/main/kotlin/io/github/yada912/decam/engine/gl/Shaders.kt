package io.github.yada912.decam.engine.gl

/** What a compiled program does. A feature that is off is not compiled in, so it costs nothing. */
internal data class ShaderKey(
    val style: Boolean = false,
    val lut: Boolean = false,
    val overlays: Boolean = false,
    val monitorAfterLut: Boolean = false,
)

internal object Shaders {
    const val VERTEX = """#version 300 es
        uniform mat4 uUvMatrix;
        out vec2 vUv;
        out vec2 vScreen;
        void main() {
            // One oversized triangle covers the screen without the seam that two triangles have.
            vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
            vScreen = p;
            vUv = (uUvMatrix * vec4(p, 0.0, 1.0)).xy;
            gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
        }
    """

    private const val OES_HEADER = """#version 300 es
        #extension GL_OES_EGL_image_external_essl3 : require
        precision highp float;
        precision highp sampler3D;
        uniform samplerExternalOES uCamera;
        in vec2 vUv;
        in vec2 vScreen;
        out vec4 outColor;
        float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
    """

    private const val STYLE = """
        uniform vec4 uStyle; // contrast, saturation, warmth, strength
        vec3 applyStyle(vec3 c) {
            float y = luma(c);
            // The curve bends around middle grey, so exposure looks unchanged.
            float curved = mix(y, y * y * (3.0 - 2.0 * y), uStyle.x);
            vec3 toned = c * (curved / max(y, 1e-4));
            float grey = luma(toned);
            // Skin sits in a narrow band of hue. Inside it the look is held back.
            float cb = c.b - y, cr = c.r - y;
            float skin = smoothstep(0.02, 0.08, cr) * smoothstep(0.02, 0.08, -cb) * (1.0 - smoothstep(0.30, 0.45, cr));
            float amount = uStyle.w * (1.0 - 0.6 * skin);
            vec3 result = mix(vec3(grey), toned, uStyle.y) + uStyle.z * vec3(0.06, 0.0, -0.06) * (1.0 - grey);
            return clamp(mix(c, result, amount), 0.0, 1.0);
        }
    """

    private const val LUT = """
        uniform sampler3D uLut;
        uniform float uLutSize;
        uniform vec3 uLutMin;
        uniform vec3 uLutMax;
        vec3 node(ivec3 p) { return texelFetch(uLut, p, 0).rgb; }
        // Tetrahedral, and the same maths as CubeLut.sample, so exports match the viewfinder.
        vec3 applyLut(vec3 c) {
            vec3 p = clamp((c - uLutMin) / (uLutMax - uLutMin), 0.0, 1.0) * (uLutSize - 1.0);
            ivec3 i = min(ivec3(p), ivec3(int(uLutSize) - 2));
            vec3 f = p - vec3(i);
            vec3 a = node(i), z = node(i + 1);
            if (f.r > f.g) {
                if (f.g > f.b) return (1.0-f.r)*a + (f.r-f.g)*node(i+ivec3(1,0,0)) + (f.g-f.b)*node(i+ivec3(1,1,0)) + f.b*z;
                if (f.r > f.b) return (1.0-f.r)*a + (f.r-f.b)*node(i+ivec3(1,0,0)) + (f.b-f.g)*node(i+ivec3(1,0,1)) + f.g*z;
                return (1.0-f.b)*a + (f.b-f.r)*node(i+ivec3(0,0,1)) + (f.r-f.g)*node(i+ivec3(1,0,1)) + f.g*z;
            }
            if (f.b > f.g) return (1.0-f.b)*a + (f.b-f.g)*node(i+ivec3(0,0,1)) + (f.g-f.r)*node(i+ivec3(0,1,1)) + f.r*z;
            if (f.b > f.r) return (1.0-f.g)*a + (f.g-f.b)*node(i+ivec3(0,1,0)) + (f.b-f.r)*node(i+ivec3(0,1,1)) + f.r*z;
            return (1.0-f.g)*a + (f.g-f.r)*node(i+ivec3(0,1,0)) + (f.r-f.b)*node(i+ivec3(1,1,0)) + f.b*z;
        }
    """

    private const val OVERLAYS = """
        uniform vec2 uTexel;       // one output pixel, in screen units
        uniform mat4 uUvMatrixF;
        uniform vec4 uPeaking;     // rgb, threshold. A threshold of 0 or less is off.
        uniform vec2 uZebra;       // low and high IRE. A negative value is off.
        uniform float uFalseColor; // 0 or 1
        float cameraLuma(vec2 screen) { return luma(texture(uCamera, (uUvMatrixF * vec4(screen, 0.0, 1.0)).xy).rgb); }
        vec3 falseColor(float ire) {
            if (ire < 2.5) return vec3(0.35, 0.0, 0.55);
            if (ire < 10.0) return vec3(0.0, 0.25, 0.85);
            if (ire >= 38.0 && ire < 46.0) return vec3(0.10, 0.70, 0.20); // middle grey
            if (ire >= 52.0 && ire < 60.0) return vec3(1.0, 0.55, 0.65);  // light skin
            if (ire >= 97.0) return vec3(0.95, 0.0, 0.0);
            if (ire >= 90.0) return vec3(1.0, 0.90, 0.0);
            return vec3(ire / 100.0);
        }
        vec3 applyOverlays(vec3 shown, vec3 signal) {
            float ire = luma(signal) * 100.0;
            if (uFalseColor > 0.5) shown = falseColor(ire);
            float stripe = mod(gl_FragCoord.x + gl_FragCoord.y, 16.0);
            if (uZebra.x >= 0.0 && ire >= uZebra.x && ire < uZebra.x + 5.0 && stripe < 4.0) shown = vec3(0.55);
            // The two patterns lean opposite ways, so they can be told apart without colour.
            float back = mod(gl_FragCoord.x - gl_FragCoord.y, 16.0);
            if (uZebra.y >= 0.0 && ire >= uZebra.y && back < 8.0) shown = vec3(0.0);
            if (uPeaking.a > 0.0) {
                float gx = cameraLuma(vScreen + vec2(uTexel.x, 0.0)) - cameraLuma(vScreen - vec2(uTexel.x, 0.0));
                float gy = cameraLuma(vScreen + vec2(0.0, uTexel.y)) - cameraLuma(vScreen - vec2(0.0, uTexel.y));
                if (length(vec2(gx, gy)) > uPeaking.a) shown = uPeaking.rgb;
            }
            return shown;
        }
    """

    fun main(key: ShaderKey): String = buildString {
        append(OES_HEADER)
        if (key.style) append(STYLE)
        if (key.lut) append(LUT)
        if (key.overlays) append(OVERLAYS)
        append("void main() {\n vec3 c = texture(uCamera, vUv).rgb;\n")
        if (key.style) append(" c = applyStyle(c);\n")
        append(" vec3 signal = c;\n")
        if (key.lut) append(" c = applyLut(c);\n")
        if (key.lut && key.monitorAfterLut) append(" signal = c;\n")
        if (key.overlays) append(" c = applyOverlays(c, signal);\n")
        append(" outColor = vec4(c, 1.0);\n}\n")
    }

    /**
     * Packs four grey pixels into each RGBA texel and pads the bottom third with neutral chroma, so
     * the buffer read by the CPU is already a complete NV21 image. That is a quarter of the bytes
     * of an RGBA readback, with no conversion afterwards.
     */
    const val LUMA_PACK = OES_HEADER + """
        uniform vec2 uLumaSize;
        uniform mat4 uUvMatrixF;
        float at(float x, float y) {
            vec2 s = vec2((x + 0.5) / uLumaSize.x, 1.0 - (y + 0.5) / uLumaSize.y);
            return luma(texture(uCamera, (uUvMatrixF * vec4(s, 0.0, 1.0)).xy).rgb);
        }
        void main() {
            float row = uLumaSize.y * 1.5 - floor(gl_FragCoord.y) - 1.0;
            if (row >= uLumaSize.y) { outColor = vec4(128.0 / 255.0); return; }
            float x = floor(gl_FragCoord.x) * 4.0;
            outColor = vec4(at(x, row), at(x + 1.0, row), at(x + 2.0, row), at(x + 3.0, row));
        }
    """

    const val SCOPE_DRAW = """#version 300 es
        precision mediump float;
        uniform sampler2D uScope;
        in vec2 vScreen;
        out vec4 outColor;
        void main() { outColor = texture(uScope, vScreen); }
    """

    const val BINS = 256
    const val PARADE_COLUMNS = 128
    const val PARADE_LEVELS = 128
    const val BIN_COUNT = BINS * 4 + PARADE_COLUMNS * PARADE_LEVELS * 3
    const val SCOPE_WIDTH = PARADE_COLUMNS * 3
    const val SCOPE_HEIGHT = PARADE_LEVELS

    private const val BIN_BUFFER = "layout(std430, binding = 0) buffer Bins { uint bins[]; };\n"

    const val SCOPE_CLEAR = """#version 310 es
        layout(local_size_x = 64) in;
        $BIN_BUFFER
        void main() { if (gl_GlobalInvocationID.x < uint($BIN_COUNT)) bins[gl_GlobalInvocationID.x] = 0u; }
    """

    /** Counts every pixel of the small scene: R, G, B and luma histograms, then the parade grid. */
    const val SCOPE_COUNT = """#version 310 es
        precision highp float;
        layout(local_size_x = 8, local_size_y = 8) in;
        uniform highp sampler2D uScene;
        uniform int uParade;
        $BIN_BUFFER
        void main() {
            ivec2 size = textureSize(uScene, 0);
            ivec2 p = ivec2(gl_GlobalInvocationID.xy);
            if (p.x >= size.x || p.y >= size.y) return;
            vec3 c = texelFetch(uScene, p, 0).rgb;
            float y = dot(c, vec3(0.2126, 0.7152, 0.0722));
            if (uParade == 0) {
                ivec4 b = ivec4(vec4(c, y) * 255.0 + 0.5);
                for (int i = 0; i < 4; i++) atomicAdd(bins[i * $BINS + b[i]], 1u);
            } else {
                int column = p.x * $PARADE_COLUMNS / size.x;
                ivec3 level = ivec3(c * float($PARADE_LEVELS - 1) + 0.5);
                for (int i = 0; i < 3; i++)
                    atomicAdd(bins[$BINS * 4 + ((i * $PARADE_COLUMNS + column) * $PARADE_LEVELS) + level[i]], 1u);
            }
        }
    """

    /** Turns the counts into a picture on the GPU, so the CPU never waits to read them back. */
    const val SCOPE_RESOLVE = """#version 310 es
        precision highp float;
        precision highp image2D;
        layout(local_size_x = 8, local_size_y = 8) in;
        uniform int uParade;
        uniform float uPixels;
        layout(rgba8, binding = 0) writeonly uniform image2D uOut;
        $BIN_BUFFER
        void main() {
            ivec2 p = ivec2(gl_GlobalInvocationID.xy);
            if (p.x >= $SCOPE_WIDTH || p.y >= $SCOPE_HEIGHT) return;
            vec4 color = vec4(0.0, 0.0, 0.0, 0.62);
            if (uParade == 1) {
                int channel = p.x / $PARADE_COLUMNS;
                uint n = bins[$BINS * 4 + p.x * $PARADE_LEVELS + p.y];
                float expected = uPixels / float($PARADE_COLUMNS);
                float v = 1.0 - exp(-float(n) / expected * 24.0);
                color.rgb += v * vec3(channel == 0, channel == 1, channel == 2) + v * 0.25;
            } else {
                int bin = p.x * $BINS / $SCOPE_WIDTH;
                float height = float(p.y) / float($SCOPE_HEIGHT);
                vec4 v;
                // Square root, so a few clipped pixels still show next to a tall peak.
                for (int i = 0; i < 4; i++) v[i] = sqrt(float(bins[i * $BINS + bin]) / uPixels * 12.0);
                color.rgb += 0.35 * vec3(greaterThan(v.rgb, vec3(height)));
                if (v.a > height) color.rgb = mix(color.rgb, vec3(0.92), 0.55);
            }
            imageStore(uOut, p, clamp(color, 0.0, 1.0));
        }
    """
}
