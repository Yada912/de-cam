package io.github.yada912.decam.engine.gl

/** What a compiled program does. A feature that is off is not compiled in, so it costs nothing. */
internal data class ShaderKey(
    /** The automatic mode's own correction, before any style. */
    val look: Boolean = false,
    val style: Boolean = false,
    val lut: Boolean = false,
    val overlays: Boolean = false,
    val monitorAfterLut: Boolean = false,
    /** For small screens: looks at several points per pixel, so fine detail is not skipped over. */
    val dense: Boolean = false,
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

    private const val LOOK = """
        uniform vec3 uLook; // red, blue, shadow lift
        // The same maths as AutoLook.apply.
        vec3 applyLook(vec3 c) {
            float keep = 1.0 - smoothstep(0.85, 1.0, max(c.r, max(c.g, c.b)));
            vec3 t = c * vec3(1.0 + (uLook.x - 1.0) * keep, 1.0, 1.0 + (uLook.y - 1.0) * keep);
            float y = luma(c);
            float dark = 1.0 - min(y, 1.0);
            return clamp(t * (y / max(luma(t), 1e-4) * (1.0 + 2.0 * uLook.z * dark * dark * dark * dark)), 0.0, 1.0);
        }
    """

    private const val STYLE = """
        uniform vec4 uStyle; // tone, colour, warmth, intensity
        uniform vec2 uGrain; // amount, and a number that changes with every frame
        // The same maths as PhotoStyle.apply, so a saved photo matches the viewfinder.
        vec3 applyStyle(vec3 c) {
            float y = min(luma(c), 1.0);
            float tone = uStyle.x, color = uStyle.y;
            float curved = tone < 0.0 ? mix(y, y * y * (3.0 - 2.0 * y) * 0.92, -tone) : mix(y, 1.0 - pow(1.0 - y, 1.5), tone);
            float cb = c.b - y, cr = c.r - y;
            float skin = smoothstep(0.02, 0.08, cr) * smoothstep(0.02, 0.08, -cb) * (1.0 - smoothstep(0.30, 0.45, cr));
            float held = 1.0 - 0.6 * skin * (1.0 + min(color, 0.0));
            float saturation = color < 0.0 ? 1.0 + color : 1.0 + 0.6 * color;
            vec3 toned = c * (curved / max(y, 1e-4));
            vec3 result = vec3(curved) + (toned - curved) * mix(1.0, saturation, held);
            result += uStyle.z * 0.09 * (1.0 - curved) * held * vec3(1.0, 0.0, -1.0);
            c = clamp(mix(c, result, uStyle.w), 0.0, 1.0);
            if (uGrain.x > 0.0) {
                uvec2 p = uvec2(gl_FragCoord.xy) + uvec2(uint(uGrain.y) * 1973u);
                uint h = p.x * 374761393u + p.y * 668265263u;
                h = (h ^ (h >> 13)) * 1274126177u;
                h ^= h >> 16;
                float g = luma(c);
                c = clamp(c + (float(h & 65535u) / 65535.0 - 0.5) * uGrain.x * 0.9 * g * (1.0 - g), 0.0, 1.0);
            }
            return c;
        }
    """

    /** Shared with the editor, so a LUT looks the same in both. */
    const val LUT = """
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
        uniform int uView;         // 0 picture, 1 false colour, 2 clipping, 3 focus map
        uniform vec2 uClip;        // lowest and highest IRE that still hold detail
        uniform vec2 uFootprint;   // one drawn pixel, in screen units
        float cameraLuma(vec2 screen) { return luma(texture(uCamera, (uUvMatrixF * vec4(screen, 0.0, 1.0)).xy).rgb); }
        float edge(vec2 at) {
            float gx = cameraLuma(at + vec2(uTexel.x, 0.0)) - cameraLuma(at - vec2(uTexel.x, 0.0));
            float gy = cameraLuma(at + vec2(0.0, uTexel.y)) - cameraLuma(at - vec2(0.0, uTexel.y));
            return length(vec2(gx, gy));
        }
        float strongestEdge() {
        #ifdef DENSE
            vec2 q = uFootprint * 0.25;
            return max(max(edge(vScreen + q), edge(vScreen - q)), max(edge(vScreen + vec2(q.x, -q.y)), edge(vScreen + vec2(-q.x, q.y))));
        #else
            return edge(vScreen);
        #endif
        }
        // How sharp the neighbourhood is, from blue for soft to red for sharp.
        vec3 focusMap(float grey) {
            vec2 r = max(uTexel * 5.0, uFootprint);
            float s = edge(vScreen) + edge(vScreen + r) + edge(vScreen - r) + edge(vScreen + vec2(r.x, -r.y)) + edge(vScreen + vec2(-r.x, r.y));
            float t = clamp(s / 5.0 / max(uPeaking.a, 0.01), 0.0, 1.0);
            vec3 heat = clamp(vec3(3.0 * t - 1.2, 1.6 - abs(3.2 * t - 1.6), 1.2 - 3.0 * t), 0.0, 1.0);
            return mix(vec3(grey * 0.6), heat, 0.25 + 0.55 * t);
        }
        vec3 clipping(vec3 signal, float ire) {
            bvec3 lost = greaterThanEqual(signal * 100.0, vec3(uClip.y));
            if (all(lost)) return vec3(1.0, 0.0, 0.0);
            // One lost channel already bends the colour, so it is shown in that colour.
            if (any(lost)) return mix(vec3(ire / 100.0), vec3(lost), 0.75);
            if (ire <= uClip.x) return vec3(0.1, 0.3, 1.0);
            return vec3(ire / 100.0 * 0.75);
        }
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
            if (uView == 1) shown = falseColor(ire);
            if (uView == 2) shown = clipping(signal, ire);
            if (uView == 3) return focusMap(ire / 100.0);
            float stripe = mod(gl_FragCoord.x + gl_FragCoord.y, 16.0);
            if (uZebra.x >= 0.0 && ire >= uZebra.x && ire < uZebra.x + 5.0 && stripe < 4.0) shown = vec3(0.55);
            // The two patterns lean opposite ways, so they can be told apart without colour.
            float back = mod(gl_FragCoord.x - gl_FragCoord.y, 16.0);
            if (uZebra.y >= 0.0 && ire >= uZebra.y && back < 8.0) shown = vec3(0.0);
            if (uPeaking.a > 0.0 && strongestEdge() > uPeaking.a) shown = uPeaking.rgb;
            return shown;
        }
    """

    fun main(key: ShaderKey): String = buildString {
        append(OES_HEADER)
        if (key.dense) append("\n#define DENSE\n")
        if (key.look) append(LOOK)
        if (key.style) append(STYLE)
        if (key.lut) append(LUT)
        if (key.overlays) append(OVERLAYS)
        append("void main() {\n vec3 c = texture(uCamera, vUv).rgb;\n")
        if (key.look) append(" c = applyLook(c);\n")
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
    private const val GRID = PARADE_COLUMNS * PARADE_LEVELS
    const val WAVEFORM_AT = BINS * 4 + GRID * 3
    const val VECTOR_AT = WAVEFORM_AT + GRID
    const val BIN_COUNT = VECTOR_AT + GRID
    const val SCOPE_WIDTH = PARADE_COLUMNS * 3
    const val SCOPE_HEIGHT = PARADE_LEVELS

    private const val BIN_BUFFER = "layout(std430, binding = 0) buffer Bins { uint bins[]; };\n"

    const val SCOPE_CLEAR = """#version 310 es
        layout(local_size_x = 64) in;
        $BIN_BUFFER
        void main() { if (gl_GlobalInvocationID.x < uint($BIN_COUNT)) bins[gl_GlobalInvocationID.x] = 0u; }
    """

    /** Counts every pixel of the small scene into the tables that are wanted: histograms, parade, waveform, vectorscope. */
    const val SCOPE_COUNT = """#version 310 es
        precision highp float;
        layout(local_size_x = 8, local_size_y = 8) in;
        uniform highp sampler2D uScene;
        uniform int uWanted; // One bit per scope, in the order of ScopeRenderer.
        $BIN_BUFFER
        void main() {
            ivec2 size = textureSize(uScene, 0);
            ivec2 p = ivec2(gl_GlobalInvocationID.xy);
            if (p.x >= size.x || p.y >= size.y) return;
            vec3 c = texelFetch(uScene, p, 0).rgb;
            float y = dot(c, vec3(0.2126, 0.7152, 0.0722));
            int column = p.x * $PARADE_COLUMNS / size.x;
            if ((uWanted & 1) != 0) {
                ivec4 b = ivec4(vec4(c, y) * 255.0 + 0.5);
                for (int i = 0; i < 4; i++) atomicAdd(bins[i * $BINS + b[i]], 1u);
            }
            if ((uWanted & 2) != 0) atomicAdd(bins[$WAVEFORM_AT + column * $PARADE_LEVELS + int(y * float($PARADE_LEVELS - 1) + 0.5)], 1u);
            if ((uWanted & 4) != 0) {
                ivec3 level = ivec3(c * float($PARADE_LEVELS - 1) + 0.5);
                for (int i = 0; i < 3; i++)
                    atomicAdd(bins[$BINS * 4 + ((i * $PARADE_COLUMNS + column) * $PARADE_LEVELS) + level[i]], 1u);
            }
            if ((uWanted & 8) != 0) {
                // Rec.709 colour difference, -0.5 to 0.5 on both axes.
                vec2 chroma = clamp(vec2((c.b - y) / 1.8556, (c.r - y) / 1.5748) + 0.5, 0.0, 1.0);
                ivec2 at = ivec2(chroma * float($PARADE_LEVELS - 1) + 0.5);
                atomicAdd(bins[$VECTOR_AT + at.x * $PARADE_LEVELS + at.y], 1u);
            }
        }
    """

    /** Turns the counts into a picture on the GPU, so the CPU never waits to read them back. */
    const val SCOPE_RESOLVE = """#version 310 es
        precision highp float;
        precision highp image2D;
        layout(local_size_x = 8, local_size_y = 8) in;
        uniform int uKind; // The place in the order of ScopeRenderer.
        uniform float uPixels;
        layout(rgba8, binding = 0) writeonly uniform image2D uOut;
        $BIN_BUFFER
        void main() {
            ivec2 p = ivec2(gl_GlobalInvocationID.xy);
            if (p.x >= $SCOPE_WIDTH || p.y >= $SCOPE_HEIGHT) return;
            vec4 color = vec4(0.0, 0.0, 0.0, 0.62);
            // Guide lines at every quarter.
            if (uKind != 0 && p.y % 32 == 0) color.rgb += 0.14;
            if (uKind == 1) {
                uint n = bins[$WAVEFORM_AT + (p.x * $PARADE_COLUMNS / $SCOPE_WIDTH) * $PARADE_LEVELS + p.y];
                float v = 1.0 - exp(-float(n) / (uPixels / float($PARADE_COLUMNS)) * 24.0);
                color.rgb += v * 0.95;
            } else if (uKind == 3) {
                int column = p.x * $PARADE_COLUMNS / $SCOPE_WIDTH;
                vec2 chroma = vec2(column, p.y) / float($PARADE_LEVELS - 1) - 0.5;
                uint n = bins[$VECTOR_AT + column * $PARADE_LEVELS + p.y];
                float v = 1.0 - exp(-float(n) / uPixels * 900.0);
                vec3 tint = 0.6 + vec3(1.5748 * chroma.y, -0.1873 * chroma.x - 0.4681 * chroma.y, 1.8556 * chroma.x) * 1.6;
                if (column == 64) color.rgb += 0.14;
                // Every skin tone, light or dark, falls near this one line.
                vec2 skin = normalize(vec2(-0.55, 0.835));
                if (dot(chroma, skin) > 0.0 && abs(chroma.x * skin.y - chroma.y * skin.x) < 0.004) color.rgb += vec3(0.35, 0.22, 0.12);
                color.rgb += v * tint;
            } else if (uKind == 2) {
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
