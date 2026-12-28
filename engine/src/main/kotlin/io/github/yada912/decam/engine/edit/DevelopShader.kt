package io.github.yada912.decam.engine.edit

import io.github.yada912.decam.engine.gl.Shaders

/** What the program for one recipe has to do. A part that is off is not compiled in. */
internal data class DevelopKey(
    /** Noise reduction, sharpening and texture, which look at many pixels for each one. */
    val detail: Boolean = false,
    val curve: Boolean = false,
    val lut: Boolean = false,
    val map: Boolean = false,
    val masks: Boolean = false,
    val spots: Boolean = false,
    val fringe: Boolean = false,
    val effects: Boolean = false,
)

/**
 * The one program that develops a picture. Preview, saved photo and video all go through it, so what is
 * seen is what is saved. Its first half works in linear light, as the sensor does, and its second half in
 * display values, as the eye does.
 */
internal object DevelopShader {
    const val VERTEX = """#version 300 es
        out vec2 vPlace;
        uniform bool uTopDown; // Row 0 is the top one when the result is read back, and the bottom one on a screen.
        void main() {
            vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
            vPlace = uTopDown ? p : vec2(p.x, 1.0 - p.y);
            gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
        }
    """

    private const val HEAD = """
        precision highp float;
        precision highp int; // Without this a phone may count in 16 bits, and grain needs 32.
        precision highp sampler3D;
        in vec2 vPlace;
        out vec4 outColor;
        uniform vec4 uTile;       // the part of the result being drawn: left, top, width, height
        uniform vec3 uBackground;
        uniform mat3 uGeometry;   // result to upright picture
        uniform vec3 uLens;       // see EditGeometry.lens
        uniform vec2 uPixel;      // one pixel of the full-size picture, in upright units
        uniform vec2 uOutSize;    // the full-size result in pixels
        uniform vec3 uGain;
        uniform float uShoulder;  // where highlights start to bend. 1 cuts them off hard, as the JPEG did.
        uniform float uCorners;
        uniform vec4 uLight;      // highlights, shadows, dehaze, clarity
        float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
        vec3 toDisplay(vec3 c) {
            c = max(c, 0.0);
            return mix(1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, 12.92 * c, vec3(lessThanEqual(c, vec3(0.0031308))));
        }
        vec3 toLinear(vec3 c) {
            return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, vec3(lessThanEqual(c, vec3(0.04045))));
        }
        float toDisplay(float v) { return toDisplay(vec3(v)).x; }
        float toLinear(float v) { return toLinear(vec3(v)).x; }
        uint hash(uvec2 p) {
            uint h = p.x * 374761393u + p.y * 668265263u;
            h = (h ^ (h >> 13)) * 1274126177u;
            return h ^ (h >> 16);
        }
    """

    private const val SOURCE = """
        uniform sampler2D uPicture; // linear light
        uniform mat3 uStored;       // upright picture to stored picture
        uniform vec4 uLoaded;       // the part of the stored picture that is in the texture
        vec3 load(vec2 uv) {
            vec2 s = (uStored * vec3(clamp(uv, 0.0, 1.0), 1.0)).xy;
            return texture(uPicture, (s - uLoaded.xy) / uLoaded.zw).rgb;
        }
    """

    /** Turns a frame of video into an ordinary texture in linear light, so that video needs no program of its own. */
    const val FRAME = """#version 300 es
        #extension GL_OES_EGL_image_external_essl3 : require
        precision highp float;
        uniform samplerExternalOES uPicture;
        uniform mat4 uFrame;
        in vec2 vPlace;
        out vec4 outColor;
        void main() {
            vec3 c = texture(uPicture, (uFrame * vec4(vPlace.x, 1.0 - vPlace.y, 0.0, 1.0)).xy).rgb;
            outColor = vec4(mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, vec3(lessThanEqual(c, vec3(0.04045)))), 1.0);
        }
    """

    private const val FRINGE = """
        uniform vec2 uFringe;
        vec3 pick(vec2 uv) {
            vec2 d = uv - 0.5;
            return vec3(load(0.5 + d * (1.0 + uFringe.x)).r, load(uv).g, load(0.5 + d * (1.0 + uFringe.y)).b);
        }
    """

    private const val SPOTS = """
        uniform int uSpotCount;
        uniform vec4 uSpots[12];     // place, and the way to its source
        uniform vec4 uSpotLook[12];  // colour match, and radius as a share of the long side
        vec3 at(vec2 uv) {
            vec3 c = pick(uv);
            vec2 shape = 1.0 / uPixel / max(1.0 / uPixel.x, 1.0 / uPixel.y);
            for (int i = 0; i < uSpotCount; i++) {
                float d = length((uv - uSpots[i].xy) * shape) / uSpotLook[i].w;
                if (d < 1.0) c = mix(pick(uv + uSpots[i].zw) * uSpotLook[i].rgb, c, smoothstep(0.65, 1.0, d));
            }
            return c;
        }
    """

    /** Works on square roots of light, where noise is about as strong in the dark as in the bright. */
    private const val DETAIL = """
        uniform vec4 uDetail;  // noise, colour noise, sharpening, texture
        uniform vec3 uDetail2; // sharpening radius, edges only, texture radius, both radii in pixels
        vec3 root(vec2 uv) { return sqrt(max(at(uv), 0.0)); }
        vec3 detailed(vec2 uv) {
            vec3 here = root(uv);
            float y = luma(here);
            vec3 colour = here - y;
            float clean = y;
            if (uDetail.x > 0.0) {
                float range = 0.015 + 0.10 * uDetail.x;
                float sum = 0.0, total = 0.0;
                for (int j = -2; j <= 2; j++) for (int i = -2; i <= 2; i++) {
                    float v = luma(root(uv + vec2(i, j) * uPixel * 1.25));
                    float w = exp(-float(i * i + j * j) / 5.0 - (v - y) * (v - y) / (2.0 * range * range));
                    sum += v * w;
                    total += w;
                }
                clean = mix(y, sum / total, min(1.0, uDetail.x * 1.6));
            }
            if (uDetail.y > 0.0) {
                vec3 sum = vec3(0.0);
                float total = 0.0;
                for (int j = -2; j <= 2; j++) for (int i = -2; i <= 2; i++) {
                    vec3 v = root(uv + vec2(i, j) * uPixel * (1.5 + 2.5 * uDetail.y));
                    float l = luma(v);
                    vec3 d = (v - l) - colour;
                    // Brightness marks the edges that colour must not run over.
                    float w = exp(-float(i * i + j * j) / 6.0 - (l - y) * (l - y) * 60.0 - dot(d, d) * 25.0);
                    sum += (v - l) * w;
                    total += w;
                }
                colour = mix(colour, sum / total, min(1.0, uDetail.y * 1.6));
            }
            float result = clean;
            if (uDetail.z > 0.0) {
                float sum = y * 2.0, low = y, high = y;
                for (int i = 0; i < 12; i++) {
                    float a = float(i) * 0.5235988;
                    float reach = i % 2 == 0 ? 0.8 : 1.6;
                    float v = luma(root(uv + vec2(cos(a), sin(a)) * reach * uDetail2.x * uPixel));
                    sum += v;
                    low = min(low, v);
                    high = max(high, v);
                }
                float edge = uDetail2.y > 0.0 ? smoothstep(uDetail2.y * 0.06, uDetail2.y * 0.18, high - low) : 1.0;
                result += clamp((clean - sum / 14.0) * uDetail.z * 2.5, -0.12, 0.12) * edge;
            }
            if (uDetail.w != 0.0) {
                float sum = 0.0;
                for (int i = 0; i < 16; i++) {
                    float a = float(i) * 0.3926991;
                    sum += luma(root(uv + vec2(cos(a), sin(a)) * (i % 2 == 0 ? 0.55 : 1.0) * uDetail2.z * uPixel));
                }
                float d = y - sum / 16.0;
                // Strong edges stay as they are. Lifting them too would draw bright lines around things.
                result += uDetail.w * d * (1.0 - smoothstep(0.08, 0.25, abs(d)));
            }
            vec3 c = max(vec3(result) + colour, 0.0);
            return c * c;
        }
    """

    private const val MASKS = """
        uniform sampler2D uMasks;
        uniform int uMaskCount;
        uniform vec4 uMaskLight[4]; // exposure, contrast, highlights, shadows
        uniform vec3 uMaskGain[4];
        uniform vec4 uMaskMore[4];  // saturation, clarity, lowest and highest brightness
        uniform int uShowMask;      // the mask to paint red, or -1
    """

    private const val EFFECTS = """
        uniform vec3 uVignette; // amount, size, feather
        uniform vec2 uGrain;    // amount, grain size in pixels of the full-size result
        float speck(vec2 p) { return float(hash(uvec2(p)) & 65535u) / 65535.0 - 0.5; }
        vec3 effects(vec3 c, vec2 place) {
            if (uVignette.x != 0.0) {
                float r = length(place * 2.0 - 1.0) * 0.7071;
                float middle = 0.25 + 0.75 * uVignette.y, soft = 0.06 + 0.6 * uVignette.z;
                float w = smoothstep(middle - soft, middle + soft, r) * abs(uVignette.x);
                c = uVignette.x < 0.0 ? c * (1.0 - 0.9 * w) : mix(c, vec3(1.0), 0.9 * w);
            }
            if (uGrain.x > 0.0) {
                vec2 p = place * uOutSize / uGrain.y + 16.0;
                vec2 i = floor(p), f = p - i;
                float n = uGrain.y <= 1.0 ? speck(i)
                    : mix(mix(speck(i), speck(i + vec2(1, 0)), f.x), mix(speck(i + vec2(0, 1)), speck(i + vec2(1, 1)), f.x), f.y) * 1.4;
                float y = luma(c);
                c += n * uGrain.x * 0.9 * y * (1.0 - y);
            }
            return clamp(c, 0.0, 1.0);
        }
    """

    private const val MAIN = """
        uniform sampler2D uMap;
        uniform sampler2D uCurve;
        void main() {
            vec2 place = uTile.xy + vPlace * uTile.zw;
            if (any(lessThan(place, vec2(0.0))) || any(greaterThan(place, vec2(1.0)))) { outColor = vec4(uBackground, 1.0); return; }
            vec3 q = uGeometry * vec3(place, 1.0);
            vec2 d = q.xy / q.z - 0.5;
            vec2 r = d * uLens.xy;
            d *= (1.0 + uLens.z * dot(r, r)) / (1.0 + max(uLens.z, 0.0));
            vec2 uv = 0.5 + d;
            // Only seen while cropping: beyond the edge of a tilted picture there is nothing.
            if (any(lessThan(uv, vec2(-0.0005))) || any(greaterThan(uv, vec2(1.0005)))) { outColor = vec4(uBackground, 1.0); return; }

        #ifdef DETAIL
            vec3 c = detailed(uv);
        #else
            vec3 c = at(uv);
        #endif
            float shape = clamp(toDisplay(luma(c)), 0.0, 1.0);
        #ifdef MAP
            // In raw pictures light goes beyond white. There the shape is the light itself.
            float beyond = luma(c);
            vec2 ab = texture(uMap, uv).rg;
            shape = beyond > 1.0 ? 1.0 : clamp(ab.x * shape + ab.y, 0.0, 1.0);
            float light = max(toLinear(shape), beyond > 1.0 ? beyond : 0.0);
        #else
            float light = luma(c);
        #endif
            vec3 gain = uGain;
            vec4 local = uLight;
            float contrast = 0.0, saturation = 0.0;
        #ifdef MASKS
            vec4 area = texture(uMasks, uv);
            float own = toDisplay(luma(c));
            float shown = 0.0;
            for (int i = 0; i < uMaskCount; i++) {
                float w = area[i];
                if (uMaskMore[i].z > 0.0) w *= smoothstep(uMaskMore[i].z - 0.08, uMaskMore[i].z + 0.02, own);
                if (uMaskMore[i].w < 1.0) w *= 1.0 - smoothstep(uMaskMore[i].w - 0.02, uMaskMore[i].w + 0.08, own);
                gain *= exp2(uMaskLight[i].x * w) * mix(vec3(1.0), uMaskGain[i], w);
                contrast += uMaskLight[i].y * w;
                local.xy += uMaskLight[i].zw * w;
                saturation += uMaskMore[i].x * w;
                local.w += uMaskMore[i].y * w;
                if (i == uShowMask) shown = w;
            }
        #endif
            c *= gain;
            light *= luma(gain);
            if (uCorners != 0.0) {
                float fall = dot(r, r);
                float k = exp2(uCorners * 1.5 * fall * fall);
                c *= k;
                light *= k;
            }
            shape = clamp(toDisplay(light), 0.0, 1.0);
            float stops = local.x * 1.2 * smoothstep(0.35, 1.0, shape) + local.y * 1.6 * (1.0 - smoothstep(0.0, 0.55, shape));
            if (light > 1.0 && local.x < 0.0) stops += local.x * 0.6 * min(log2(light), 2.0);
            if (stops != 0.0) {
                float k = exp2(stops);
                c *= k;
                shape = clamp(toDisplay(light * k), 0.0, 1.0);
            }
            if (uShoulder < 1.0) {
                float top = max(c.r, max(c.g, c.b));
                if (top > uShoulder) {
                    float room = 1.0 - uShoulder;
                    float bent = uShoulder + room * (1.0 - exp(-(top - uShoulder) / room));
                    c = mix(c * (bent / top), vec3(bent), 0.8 * smoothstep(1.0, 5.0, top));
                }
            }
            c = clamp(toDisplay(c), 0.0, 1.0);
            if (local.z != 0.0) {
                float veil = local.z * 0.5 * shape;
                c = clamp((c - veil * 0.9) / (1.0 - veil), 0.0, 1.0);
                shape = clamp((shape - veil * 0.9) / (1.0 - veil), 0.0, 1.0);
            }
            if (local.w != 0.0) {
                float y = luma(c);
                c = clamp(c + local.w * 0.8 * (y - shape) * sqrt(max(4.0 * y * (1.0 - y), 0.0)), 0.0, 1.0);
            }
            if (contrast != 0.0) c = contrast > 0.0 ? mix(c, c * c * (3.0 - 2.0 * c), min(contrast, 1.0)) : mix(c, 0.5 + (c - 0.5) * 0.4, min(-contrast, 1.0));
        #ifdef CURVE
            vec3 x = c * (1023.0 / 1024.0) + 0.5 / 1024.0;
            c = vec3(texture(uCurve, vec2(x.r, 0.5)).r, texture(uCurve, vec2(x.g, 0.5)).g, texture(uCurve, vec2(x.b, 0.5)).b);
        #endif
        #ifdef WITH_LUT
            c = applyLut(c);
        #endif
            if (saturation != 0.0) { float y = luma(c); c = clamp(y + (c - y) * max(1.0 + saturation, 0.0), 0.0, 1.0); }
        #ifdef EFFECTS
            c = effects(c, place);
        #endif
        #ifdef MASKS
            c = mix(c, vec3(0.95, 0.15, 0.15), 0.55 * shown);
        #endif
            outColor = vec4(c, 1.0);
        }
    """

    fun fragment(key: DevelopKey) = buildString {
        append("#version 300 es\n")
        if (key.detail) append("#define DETAIL\n")
        if (key.curve) append("#define CURVE\n")
        if (key.lut) append("#define WITH_LUT\n")
        if (key.map) append("#define MAP\n")
        if (key.masks) append("#define MASKS\n")
        if (key.effects) append("#define EFFECTS\n")
        append(HEAD)
        append(SOURCE)
        append(if (key.fringe) FRINGE else "\nvec3 pick(vec2 uv) { return load(uv); }\n")
        append(if (key.spots) SPOTS else "\nvec3 at(vec2 uv) { return pick(uv); }\n")
        if (key.detail) append(DETAIL)
        if (key.masks) append(MASKS)
        if (key.lut) append(Shaders.LUT)
        if (key.effects) append(EFFECTS)
        append(MAIN)
    }
}
