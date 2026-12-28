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

inline int lumaOf(const uint8_t* p) { return (p[0] * 54 + p[1] * 183 + p[2] * 19) >> 8; }

inline float smooth(float a, float b, float v) {
    const float t = std::clamp((v - a) / (b - a), 0.0f, 1.0f);
    return t * t * (3 - 2 * t);
}

// Mean over a square, on a small grid. Runs twice over the data, once along each axis.
void boxMean(std::vector<float>& v, int w, int h, int r) {
    std::vector<float> line(std::max(w, h));
    auto pass = [&](int count, int lines, int step, int next) {
        for (int l = 0; l < lines; ++l) {
            float* p = v.data() + static_cast<size_t>(l) * next;
            float sum = 0;
            int n = 0;
            for (int i = 0; i < std::min(r, count); ++i, ++n) sum += p[static_cast<size_t>(i) * step];
            for (int i = 0; i < count; ++i) {
                if (i + r < count) sum += p[static_cast<size_t>(i + r) * step], ++n;
                if (i - r - 1 >= 0) sum -= line[i - r - 1], --n;
                line[i] = p[static_cast<size_t>(i) * step];
                p[static_cast<size_t>(i) * step] = sum / static_cast<float>(n);
            }
        }
    };
    pass(w, h, 1, w);
    pass(h, w, w, 1);
}

// Pulls ink and paper apart where they have come close, and sharpens strokes by their own width. It works
// with what the camera caught and invents nothing, so a letter that cannot be read stays that way.
void clearBlock(const Locked& b, int left, int top, int right, int bottom, int line) {
    const int width = static_cast<int>(b.info.width), height = static_cast<int>(b.info.height);
    const int margin = std::max(4, line / 2);
    const int x0 = std::max(0, left - margin), y0 = std::max(0, top - margin);
    const int x1 = std::min(width, right + margin), y1 = std::min(height, bottom + margin);
    const int w = x1 - x0, h = y1 - y0;
    if (w < 8 || h < 8) return;
    const size_t n = static_cast<size_t>(w) * h;
    std::vector<uint8_t> luma(n);
    inBands(h, [&](int from, int to) {
        for (int y = from; y < to; ++y)
            for (int x = 0; x < w; ++x) luma[static_cast<size_t>(y) * w + x] = static_cast<uint8_t>(lumaOf(b.row(y0 + y) + (x0 + x) * 4));
    });
    // Local mean and spread on a grid a few times coarser than the letters.
    const int cell = std::clamp(line / 8, 1, 16);
    const int gw = (w + cell - 1) / cell, gh = (h + cell - 1) / cell;
    std::vector<float> mean(static_cast<size_t>(gw) * gh), square(static_cast<size_t>(gw) * gh);
    inBands(gh, [&](int from, int to) {
        for (int gy = from; gy < to; ++gy)
            for (int gx = 0; gx < gw; ++gx) {
                float s = 0, q = 0;
                int c = 0;
                for (int y = gy * cell; y < std::min(h, (gy + 1) * cell); ++y)
                    for (int x = gx * cell; x < std::min(w, (gx + 1) * cell); ++x, ++c) {
                        const float v = luma[static_cast<size_t>(y) * w + x];
                        s += v;
                        q += v * v;
                    }
                mean[static_cast<size_t>(gy) * gw + gx] = s / static_cast<float>(c);
                square[static_cast<size_t>(gy) * gw + gx] = q / static_cast<float>(c);
            }
    });
    const int reach = std::max(2, line / cell);
    boxMean(mean, gw, gh, reach);
    boxMean(square, gw, gh, reach);
    // A stroke is about a tenth of the line high.
    const int stroke = std::clamp(line / 12, 1, 6);
    const float area = static_cast<float>((2 * stroke + 1) * (2 * stroke + 1));
    inBands(h, [&](int from, int to) {
        std::vector<int> columns(w);
        for (int y = from; y < to; ++y) {
            if (y == from) {
                for (int d = -stroke; d <= stroke; ++d) {
                    const uint8_t* p = luma.data() + static_cast<size_t>(std::clamp(y + d, 0, h - 1)) * w;
                    for (int x = 0; x < w; ++x) columns[x] += p[x];
                }
            } else {
                const uint8_t* in = luma.data() + static_cast<size_t>(std::min(y + stroke, h - 1)) * w;
                const uint8_t* out = luma.data() + static_cast<size_t>(std::max(y - stroke - 1, 0)) * w;
                for (int x = 0; x < w; ++x) columns[x] += in[x] - out[x];
            }
            const float gyf = std::clamp((static_cast<float>(y) + 0.5f) / static_cast<float>(cell) - 0.5f, 0.0f, static_cast<float>(gh - 1));
            const int gy = std::min(static_cast<int>(gyf), std::max(0, gh - 2));
            const float fy = gyf - static_cast<float>(gy);
            const int gy2 = std::min(gy + 1, gh - 1);
            int sum = 0;
            for (int d = -stroke; d <= stroke; ++d) sum += columns[std::clamp(d, 0, w - 1)];
            uint8_t* p = b.row(y0 + y) + x0 * 4;
            const float edgeY = static_cast<float>(std::min(y0 > 0 ? y : h, y1 < height ? h - 1 - y : h));
            for (int x = 0; x < w; ++x, p += 4) {
                if (x > 0) sum += columns[std::min(x + stroke, w - 1)] - columns[std::max(x - stroke - 1, 0)];
                const float gxf = std::clamp((static_cast<float>(x) + 0.5f) / static_cast<float>(cell) - 0.5f, 0.0f, static_cast<float>(gw - 1));
                const int gx = std::min(static_cast<int>(gxf), std::max(0, gw - 2));
                const float fx = gxf - static_cast<float>(gx);
                const int gx2 = std::min(gx + 1, gw - 1);
                auto at = [&](const std::vector<float>& g) {
                    const float a = g[static_cast<size_t>(gy) * gw + gx] * (1 - fx) + g[static_cast<size_t>(gy) * gw + gx2] * fx;
                    const float c = g[static_cast<size_t>(gy2) * gw + gx] * (1 - fx) + g[static_cast<size_t>(gy2) * gw + gx2] * fx;
                    return a * (1 - fy) + c * fy;
                };
                const float m = at(mean);
                const float spread = std::sqrt(std::max(0.0f, at(square) - m * m));
                // An empty patch only holds noise, and must not be blown up.
                const float real = smooth(3.0f, 9.0f, spread);
                const float gain = std::clamp(58.0f / std::max(spread, 1.0f), 1.0f, 2.6f);
                const float v = luma[static_cast<size_t>(y) * w + x];
                const float detail = v - static_cast<float>(sum) / area;
                const float wanted = m + (v - m) * gain + detail * 0.9f * std::sqrt(gain);
                const float edgeX = static_cast<float>(std::min(x0 > 0 ? x : w, x1 < width ? w - 1 - x : w));
                const float fade = std::min(1.0f, std::min(edgeX, edgeY) / static_cast<float>(margin));
                const float change = (std::clamp(wanted, 0.0f, 255.0f) - v) * real * fade;
                for (int k = 0; k < 3; ++k) p[k] = static_cast<uint8_t>(std::clamp(static_cast<float>(p[k]) + change, 0.0f, 255.0f) + 0.5f * (change != 0));
            }
        }
    });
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

extern "C" JNIEXPORT jboolean JNICALL
FN(NativePhoto, clearText)(JNIEnv* env, jobject, jobject bitmap, jintArray blocks) {
    Locked b(env, bitmap);
    const jsize count = env->GetArrayLength(blocks);
    if (!b.pixels || count % 5 != 0) return JNI_FALSE;
    std::vector<jint> v(count);
    env->GetIntArrayRegion(blocks, 0, count, v.data());
    const int width = static_cast<int>(b.info.width), height = static_cast<int>(b.info.height);
    for (jsize i = 0; i < count; i += 5) {
        const int l = std::clamp(v[i], 0, width), t = std::clamp(v[i + 1], 0, height);
        const int r = std::clamp(v[i + 2], 0, width), d = std::clamp(v[i + 3], 0, height);
        if (r > l && d > t) clearBlock(b, l, t, r, d, std::clamp(v[i + 4], 4, 2000));
    }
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
