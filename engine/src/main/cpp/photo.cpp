// Pixel work on finished pictures: styles, and light gathered over many frames.
#include <jni.h>

#include <cmath>
#include <cstdint>
#include <cstring>
#include <new>

#include "locked_bitmap.h"
#include "workers.h"

namespace {

inline uint32_t hash(uint32_t x, uint32_t y) {
    uint32_t h = x * 374761393u + y * 668265263u;
    h = (h ^ (h >> 13)) * 1274126177u;
    return h ^ (h >> 16);
}

// Tetrahedral, the same maths as CubeLut.sample and the viewfinder's shader.
inline void lookUp(const float* lut, int size, const uint8_t* in, float* out) {
    const float scale = static_cast<float>(size - 1) / 255.0f;
    int i[3];
    float f[3];
    for (int c = 0; c < 3; ++c) {
        const float v = static_cast<float>(in[c]) * scale;
        i[c] = std::min(static_cast<int>(v), size - 2);
        f[c] = v - static_cast<float>(i[c]);
    }
    const int step[3] = {3, size * 3, size * size * 3};
    // Walk from the low corner to the high one along the axes, largest fraction first.
    int order[3] = {0, 1, 2};
    if (f[order[0]] < f[order[1]]) std::swap(order[0], order[1]);
    if (f[order[1]] < f[order[2]]) std::swap(order[1], order[2]);
    if (f[order[0]] < f[order[1]]) std::swap(order[0], order[1]);
    const float* a = lut + i[2] * step[2] + i[1] * step[1] + i[0] * step[0];
    const float* b = a + step[order[0]];
    const float* c = b + step[order[1]];
    const float* d = c + step[order[2]];
    const float x = f[order[0]], y = f[order[1]], z = f[order[2]];
    for (int k = 0; k < 3; ++k) out[k] = (1 - x) * a[k] + (x - y) * b[k] + (y - z) * c[k] + z * d[k];
}

struct Stack {
    int width, height;
    bool brightest;
    uint32_t frames = 0;
    std::vector<uint32_t> sums;   // Squared values, which is close to linear light. Holds 65,000 frames.
    std::vector<uint8_t> maxima;  // Used in place of sums when only the brightest value counts.
};

float gainFor(const Stack& s, float gain) {
    if (gain > 0) return gain;
    // Automatic: bring the brightest half percent close to white, but by four stops at most.
    std::vector<uint32_t> histogram(1024);
    uint32_t total = 0;
    const size_t n = static_cast<size_t>(s.width) * s.height;
    for (size_t i = 0; i < n; i += 7) {
        const uint32_t v = std::max({s.sums[i * 3], s.sums[i * 3 + 1], s.sums[i * 3 + 2]}) / s.frames;
        ++histogram[std::min<uint32_t>(v >> 6, 1023)];
        ++total;
    }
    uint32_t seen = 0;
    int bin = 1023;
    while (bin > 0 && (seen += histogram[bin]) <= total / 200) --bin;
    return std::clamp(58000.0f / static_cast<float>((bin + 1) << 6), 1.0f, 16.0f);
}

}  // namespace

#define FN(cls, name) Java_io_github_yada912_decam_engine_capture_##cls##_##name

extern "C" JNIEXPORT jboolean JNICALL
FN(NativePhoto, style)(JNIEnv* env, jobject, jobject bitmap, jfloatArray table, jint size, jfloat grain) {
    Locked b(env, bitmap);
    if (!b.pixels) return JNI_FALSE;
    std::vector<float> lut;
    if (table != nullptr) {
        if (size < 2 || size > 65 || env->GetArrayLength(table) != size * size * size * 3) return JNI_FALSE;
        lut.resize(static_cast<size_t>(size) * size * size * 3);
        env->GetFloatArrayRegion(table, 0, static_cast<jsize>(lut.size()), lut.data());
    }
    const int width = static_cast<int>(b.info.width);
    // Grain is sized by the picture, so it looks the same on 2 and on 50 megapixels.
    const int cell = std::max(1, static_cast<int>(std::max(b.info.width, b.info.height)) / 2400);
    inBands(static_cast<int>(b.info.height), [&](int from, int to) {
        for (int y = from; y < to; ++y) {
            uint8_t* p = b.row(y);
            for (int x = 0; x < width; ++x, p += 4) {
                float c[3] = {p[0] / 255.0f, p[1] / 255.0f, p[2] / 255.0f};
                if (!lut.empty()) lookUp(lut.data(), size, p, c);
                if (grain > 0) {
                    const float luma = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2];
                    const float noise = static_cast<float>(hash(x / cell, y / cell) & 0xFFFF) / 65535.0f - 0.5f;
                    // Film shows its grain in the middle tones and hides it in black and white.
                    const float add = noise * grain * 0.9f * luma * (1 - luma);
                    for (float& v : c) v += add;
                }
                for (int k = 0; k < 3; ++k) p[k] = static_cast<uint8_t>(std::clamp(c[k], 0.0f, 1.0f) * 255.0f + 0.5f);
            }
        }
    });
    return JNI_TRUE;
}

extern "C" JNIEXPORT jlong JNICALL
FN(NativeStack, create)(JNIEnv*, jobject, jint width, jint height, jboolean brightest) {
    if (width < 1 || height < 1 || static_cast<int64_t>(width) * height > 60'000'000) return 0;
    auto* s = new (std::nothrow) Stack{width, height, brightest == JNI_TRUE};
    if (!s) return 0;
    const size_t n = static_cast<size_t>(width) * height * 3;
    if (s->brightest) s->maxima.assign(n, 0);
    else s->sums.assign(n, 0);
    return reinterpret_cast<jlong>(s);
}

extern "C" JNIEXPORT jboolean JNICALL
FN(NativeStack, add)(JNIEnv* env, jobject, jlong handle, jobject buffer, jint stride) {
    auto* s = reinterpret_cast<Stack*>(handle);
    const auto* data = static_cast<const uint8_t*>(env->GetDirectBufferAddress(buffer));
    if (!s || !data || stride < s->width * 4 || s->frames >= 65'000) return JNI_FALSE;
    if (env->GetDirectBufferCapacity(buffer) < static_cast<jlong>(stride) * (s->height - 1) + s->width * 4) return JNI_FALSE;
    inBands(s->height, [&](int from, int to) {
        for (int y = from; y < to; ++y) {
            const uint8_t* p = data + static_cast<size_t>(y) * stride;
            const size_t at = static_cast<size_t>(y) * s->width * 3;
            if (s->brightest) {
                uint8_t* m = s->maxima.data() + at;
                for (int x = 0; x < s->width; ++x)
                    for (int c = 0; c < 3; ++c) m[x * 3 + c] = std::max(m[x * 3 + c], p[x * 4 + c]);
            } else {
                uint32_t* sum = s->sums.data() + at;
                for (int x = 0; x < s->width; ++x)
                    for (int c = 0; c < 3; ++c) sum[x * 3 + c] += static_cast<uint32_t>(p[x * 4 + c]) * p[x * 4 + c];
            }
        }
    });
    ++s->frames;
    return JNI_TRUE;
}

// Writes the picture so far into a bitmap of any size. [gain] multiplies light; 0 or less picks it automatically.
extern "C" JNIEXPORT jboolean JNICALL
FN(NativeStack, resolve)(JNIEnv* env, jobject, jlong handle, jobject bitmap, jfloat gain) {
    auto* s = reinterpret_cast<Stack*>(handle);
    Locked b(env, bitmap);
    if (!s || !b.pixels || s->frames == 0) return JNI_FALSE;
    const float g = s->brightest ? 1.0f : gainFor(*s, gain) / static_cast<float>(s->frames);
    const int w = static_cast<int>(b.info.width), h = static_cast<int>(b.info.height);
    inBands(h, [&](int from, int to) {
        for (int y = from; y < to; ++y) {
            const size_t row = static_cast<size_t>(static_cast<int64_t>(y) * s->height / h) * s->width;
            uint8_t* p = b.row(y);
            for (int x = 0; x < w; ++x, p += 4) {
                const size_t i = (row + static_cast<size_t>(static_cast<int64_t>(x) * s->width / w)) * 3;
                for (int c = 0; c < 3; ++c) {
                    p[c] = s->brightest ? s->maxima[i + c]
                                        : static_cast<uint8_t>(std::min(255.0f, std::sqrt(static_cast<float>(s->sums[i + c]) * g) + 0.5f));
                }
                p[3] = 255;
            }
        }
    });
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL FN(NativeStack, destroy)(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Stack*>(handle);
}
