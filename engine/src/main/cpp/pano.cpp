// Panorama stitcher. Every frame is projected onto one equirectangular canvas, so a sweep and a
// full sphere are the same job. The gyroscope gives the rough direction and the overlap with what
// is already on the canvas corrects it.
#include <jni.h>

#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <new>
#include <utility>

#include "locked_bitmap.h"
#include "workers.h"

namespace {

constexpr float kPi = 3.14159265358979f;

struct Mat {
    float m[9];
    void apply(const float* v, float* out) const {
        for (int r = 0; r < 3; ++r) out[r] = m[r * 3] * v[0] + m[r * 3 + 1] * v[1] + m[r * 3 + 2] * v[2];
    }
    Mat transposed() const { return {{m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]}}; }
};

Mat operator*(const Mat& a, const Mat& b) {
    Mat o{};
    for (int r = 0; r < 3; ++r)
        for (int c = 0; c < 3; ++c)
            for (int k = 0; k < 3; ++k) o.m[r * 3 + c] += a.m[r * 3 + k] * b.m[k * 3 + c];
    return o;
}

Mat rotation(const float* w) {
    const float angle = std::sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]);
    if (angle < 1e-9f) return {{1, 0, 0, 0, 1, 0, 0, 0, 1}};
    const float x = w[0] / angle, y = w[1] / angle, z = w[2] / angle, s = std::sin(angle), c = std::cos(angle), t = 1 - c;
    return {{t * x * x + c, t * x * y - s * z, t * x * z + s * y, t * x * y + s * z, t * y * y + c, t * y * z - s * x,
             t * x * z - s * y, t * y * z + s * x, t * z * z + c}};
}

// The inverse of rotation(), for turns well below half a circle.
void turnVector(const Mat& r, float* w) {
    const float c = std::clamp((r.m[0] + r.m[4] + r.m[8] - 1) / 2, -1.0f, 1.0f);
    const float angle = std::acos(c), k = angle < 1e-4f ? 0.5f : angle / (2 * std::sin(angle));
    w[0] = (r.m[7] - r.m[5]) * k;
    w[1] = (r.m[2] - r.m[6]) * k;
    w[2] = (r.m[3] - r.m[1]) * k;
}

// One grey level of the alignment pyramid. Values below zero mean "nothing here".
struct Grey {
    int w = 0, h = 0;
    std::vector<float> v;
    float at(int x, int y) const { return v[static_cast<size_t>(y) * w + x]; }
};

Grey halved(const Grey& g) {
    Grey o{g.w / 2, g.h / 2, {}};
    o.v.resize(static_cast<size_t>(o.w) * o.h);
    for (int y = 0; y < o.h; ++y)
        for (int x = 0; x < o.w; ++x) {
            const float a = g.at(2 * x, 2 * y), b = g.at(2 * x + 1, 2 * y), c = g.at(2 * x, 2 * y + 1), d = g.at(2 * x + 1, 2 * y + 1);
            o.v[static_cast<size_t>(y) * o.w + x] = std::min({a, b, c, d}) < 0 ? -1 : (a + b + c + d) / 4;
        }
    return o;
}

// What is remembered of each frame, so that all of them can be lined up together at the end.
struct Kept {
    Mat sensor, r;
    Grey small;
    float focal, quality, gain;
    int w, h;
};

struct Pano {
    int fullWidth = 0, top = 0, height = 0;
    uint8_t* canvas = nullptr;  // The pixels of a bitmap that stays locked, so the finished picture needs no copy. RGB plus how far inside its frame each pixel was, 0 meaning empty.
    jobject bitmap = nullptr;
    std::vector<float> sines, cosines;  // By column.
    Mat drift{{1, 0, 0, 0, 1, 0, 0, 0, 1}};
    float focalScale = 1;
    int frames = 0;
    std::vector<Kept> kept;
    Mat lastSensor{}, lastAligned{};
    double felt[3] = {}, shown[3] = {};  // Total turn in degrees, by the gyroscope and by the picture.

    uint8_t* px(int x, int y) { return canvas + (static_cast<size_t>(y) * fullWidth + x) * 4; }

    // Takes the pixels of [b] as the canvas and lets go of the one before.
    bool use(JNIEnv* env, jobject b, int newTop) {
        AndroidBitmapInfo info{};
        if (AndroidBitmap_getInfo(env, b, &info) != 0 || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.stride != info.width * 4) return false;
        const int w = static_cast<int>(info.width), h = static_cast<int>(info.height);
        if (w < 256 || w > 16'000 || newTop < 0 || h < 16 || newTop + h > w / 2) return false;
        void* pixels = nullptr;
        if (AndroidBitmap_lockPixels(env, b, &pixels) != 0) return false;
        release(env);
        fullWidth = w, height = h, top = newTop;
        canvas = static_cast<uint8_t*>(pixels);
        bitmap = env->NewGlobalRef(b);
        std::fill_n(canvas, static_cast<size_t>(w) * h * 4, uint8_t{0});
        sines.resize(w);
        cosines.resize(w);
        for (int x = 0; x < w; ++x) {
            const float yaw = ((static_cast<float>(x) + 0.5f) / static_cast<float>(w) - 0.5f) * 2 * kPi;
            sines[x] = std::sin(yaw);
            cosines[x] = std::cos(yaw);
        }
        return true;
    }

    void release(JNIEnv* env) {
        if (!canvas) return;
        // The fourth byte was the stitcher's own. From here on it is an ordinary, solid picture.
        inBands(height, [&](int from, int to) {
            for (size_t i = static_cast<size_t>(from) * fullWidth; i < static_cast<size_t>(to) * fullWidth; ++i) canvas[i * 4 + 3] = 255;
        });
        AndroidBitmap_unlockPixels(env, bitmap);
        env->DeleteGlobalRef(bitmap);
        canvas = nullptr;
    }

    bool toCanvas(const float* d, float& x, float& y) const {
        x = (std::atan2(d[0], d[1]) / (2 * kPi) + 0.5f) * static_cast<float>(fullWidth) - 0.5f;
        y = (0.5f - std::asin(std::clamp(d[2], -1.0f, 1.0f)) / kPi) * static_cast<float>(fullWidth / 2) - 0.5f - static_cast<float>(top);
        return y >= 0 && y < static_cast<float>(height - 1);
    }
};

struct Frame {
    const uint8_t* data;
    int w, h, stride;
    float f;
};

// What the canvas already shows where this frame points, drawn as the frame would see it.
Grey predict(Pano& p, const Frame& f, const Mat& r, int step) {
    Grey g{f.w / step, f.h / step, {}};
    g.v.resize(static_cast<size_t>(g.w) * g.h);
    const int block = std::max(1, static_cast<int>(std::lround(static_cast<float>(step) * static_cast<float>(p.fullWidth) / (2 * kPi * f.f))));
    inBands(g.h, [&](int from, int to) {
        for (int y = from; y < to; ++y)
            for (int x = 0; x < g.w; ++x) {
                const float u = (static_cast<float>(x) + 0.5f) * static_cast<float>(step) - static_cast<float>(f.w) / 2;
                const float v = (static_cast<float>(y) + 0.5f) * static_cast<float>(step) - static_cast<float>(f.h) / 2;
                const float n = 1 / std::sqrt(u * u + v * v + f.f * f.f);
                const float ray[3] = {u * n, -v * n, -f.f * n};
                float d[3], cx, cy;
                r.apply(ray, d);
                float& out = g.v[static_cast<size_t>(y) * g.w + x];
                out = -1;
                if (!p.toCanvas(d, cx, cy)) continue;
                // Average as many canvas pixels as one small pixel spans, or fine texture turns into noise.
                const int x0 = static_cast<int>(std::lround(cx - static_cast<float>(block - 1) / 2)), y0 = static_cast<int>(std::lround(cy - static_cast<float>(block - 1) / 2));
                if (y0 < 0 || y0 + block > p.height) continue;
                int sum = 0;
                bool full = true;
                for (int j = 0; j < block && full; ++j)
                    for (int i = 0; i < block; ++i) {
                        const uint8_t* c = p.px(((x0 + i) % p.fullWidth + p.fullWidth) % p.fullWidth, y0 + j);
                        if (c[3] == 0) {
                            full = false;
                            break;
                        }
                        sum += c[0] * 54 + c[1] * 183 + c[2] * 19;
                    }
                if (full) out = static_cast<float>(sum) / static_cast<float>(256 * block * block);
            }
    });
    return g;
}

Grey shrink(const Frame& f, int step) {
    Grey g{f.w / step, f.h / step, {}};
    g.v.resize(static_cast<size_t>(g.w) * g.h);
    inBands(g.h, [&](int from, int to) {
        for (int y = from; y < to; ++y)
            for (int x = 0; x < g.w; ++x) {
                int sum = 0;
                for (int j = 0; j < step; ++j) {
                    const uint8_t* c = f.data + static_cast<size_t>(y * step + j) * f.stride + x * step * 4;
                    for (int i = 0; i < step; ++i, c += 4) sum += c[0] * 54 + c[1] * 183 + c[2] * 19;
                }
                g.v[static_cast<size_t>(y) * g.w + x] = static_cast<float>(sum) / static_cast<float>(256 * step * step);
            }
    });
    return g;
}

constexpr int kUnknowns = 5;

bool solve(double a[kUnknowns][kUnknowns + 1]) {
    for (int c = 0; c < kUnknowns; ++c) {
        int best = c;
        for (int r = c + 1; r < kUnknowns; ++r)
            if (std::fabs(a[r][c]) > std::fabs(a[best][c])) best = r;
        if (std::fabs(a[best][c]) < 1e-9) return false;
        for (int k = 0; k <= kUnknowns; ++k) std::swap(a[c][k], a[best][k]);
        for (int r = 0; r < kUnknowns; ++r) {
            if (r == c) continue;
            const double m = a[r][c] / a[c][c];
            for (int k = c; k <= kUnknowns; ++k) a[r][k] -= m * a[c][k];
        }
    }
    return true;
}

struct Fit {
    float w[3] = {0, 0, 0};  // A small turn of the camera, in its own axes.
    float gain = 1, bias = 0;
    float error = 1e9f;
    int used = 0;
};

// Gauss-Newton on brightness. Finds the turn that lays [seen], the new frame, over [expected].
// [alone] keeps it on this thread, for callers that already share their work out.
void refine(const Grey& seen, const Grey& expected, float f, int rounds, Fit& fit, bool alone = false) {
    const float cx = static_cast<float>(seen.w) / 2, cy = static_cast<float>(seen.h) / 2;
    for (int round = 0; round < rounds; ++round) {
        const Mat turn = rotation(fit.w);
        double a[kUnknowns][kUnknowns + 1] = {};
        double error = 0;
        int used = 0;
        std::mutex lock;
        const auto work = [&](int from, int to) {
        double a_[kUnknowns][kUnknowns + 1] = {};
        double error_ = 0;
        int used_ = 0;
        for (int y = from + 1; y < to + 1; ++y)
            for (int x = 1; x < seen.w - 1; ++x) {
                const float want = expected.at(x, y);
                if (want < 0) continue;
                const float ray[3] = {(static_cast<float>(x) + 0.5f - cx) / f, -(static_cast<float>(y) + 0.5f - cy) / f, -1};
                float d[3];
                turn.apply(ray, d);
                const float px = cx + f * d[0] / -d[2] - 0.5f, py = cy - f * d[1] / -d[2] - 0.5f;
                const int ix = static_cast<int>(px), iy = static_cast<int>(py);
                if (px < 1 || py < 1 || ix >= seen.w - 2 || iy >= seen.h - 2) continue;
                const float tx = px - static_cast<float>(ix), ty = py - static_cast<float>(iy);
                const float p00 = seen.at(ix, iy), p10 = seen.at(ix + 1, iy), p01 = seen.at(ix, iy + 1), p11 = seen.at(ix + 1, iy + 1);
                const float value = (p00 * (1 - tx) + p10 * tx) * (1 - ty) + (p01 * (1 - tx) + p11 * tx) * ty;
                const float gx = fit.gain * ((p10 - p00) * (1 - ty) + (p11 - p01) * ty);
                const float gy = fit.gain * ((p01 - p00) * (1 - tx) + (p11 - p10) * tx);
                const float r = fit.gain * value + fit.bias - want;
                // Moving things and parallax give large errors. They get less say.
                const float weight = 1 / (1 + (r / 12) * (r / 12));
                const float sx = d[0] / -d[2], sy = d[1] / -d[2];
                // How the pixel moves for a small extra turn about x, y and z. Then gain and bias.
                const double j[kUnknowns] = {
                    gx * f * (sx * sy) - gy * f * (1 + sy * sy),
                    gx * f * -(1 + sx * sx) + gy * f * (sx * sy),
                    gx * f * -sy - gy * f * sx,
                    value, 1,
                };
                for (int i = 0; i < kUnknowns; ++i) {
                    for (int k = i; k < kUnknowns; ++k) a_[i][k] += weight * j[i] * j[k];
                    a_[i][kUnknowns] -= weight * j[i] * r;
                }
                error_ += std::min(std::fabs(r), 40.0f);
                ++used_;
            }
        const std::lock_guard<std::mutex> hold(lock);
        for (int i = 0; i < kUnknowns; ++i)
            for (int k = i; k <= kUnknowns; ++k) a[i][k] += a_[i][k];
        error += error_;
        used += used_;
        };
        if (alone) work(0, seen.h - 2);
        else inBands(seen.h - 2, work);
        fit.used = used;
        fit.error = used > 0 ? static_cast<float>(error / used) : 1e9f;
        if (used < 60 || round == rounds - 1) return;
        for (int i = 0; i < kUnknowns; ++i)
            for (int k = 0; k < i; ++k) a[i][k] = a[k][i];
        // Damping, so that a wall with no detail leaves the gyroscope in charge, and a pull towards a gain of one.
        const double hold = used * 1e-3;
        for (int i = 0; i < 3; ++i) a[i][i] += hold * f * f;
        a[3][3] += used * 20.0;
        a[3][kUnknowns] -= used * 20.0 * (fit.gain - 1);
        a[4][4] += used * 0.05;
        if (!solve(a)) return;
        float step[kUnknowns];
        for (int i = 0; i < kUnknowns; ++i) step[i] = static_cast<float>(a[i][kUnknowns] / a[i][i]);
        turnVector(rotation(step) * turn, fit.w);
        fit.gain += step[3];
        fit.bias += step[4];
        // Less than a fiftieth of a pixel changes nothing that can be seen.
        if (std::sqrt(step[0] * step[0] + step[1] * step[1] + step[2] * step[2]) * f < 0.02f) return;
    }
}

// [quality] is 1 for a sharp frame. A smeared one gives way to its neighbours sooner.
void blend(Pano& p, const Frame& f, const Mat& r, float gain, float quality) {
    const Mat inverse = r.transposed();
    const float hw = static_cast<float>(f.w) / 2, hh = static_cast<float>(f.h) / 2;
    const float reach = f.f / std::sqrt(hw * hw + hh * hh + f.f * f.f);  // Cosine of the frame's corner angle.
    const float forward[3] = {-r.m[2], -r.m[5], -r.m[8]};
    const float level = std::sqrt(forward[0] * forward[0] + forward[1] * forward[1]);
    const float perRadian = static_cast<float>(p.fullWidth) / (2 * kPi);
    const float middle = (std::atan2(forward[0], forward[1]) / (2 * kPi) + 0.5f) * static_cast<float>(p.fullWidth);
    const float scale = 253 * quality;
    inBands(p.height, [&](int from, int to) {
        for (int y = from; y < to; ++y) {
            const float pitch = (0.5f - (static_cast<float>(y + p.top) + 0.5f) / static_cast<float>(p.fullWidth / 2)) * kPi;
            const float cp = std::cos(pitch), sp = std::sin(pitch);
            const float along = forward[2] * sp, across = cp * level;
            if (along + across < reach) continue;  // This whole row is outside the frame.
            // Only the columns the frame can reach. In a sphere that is a small part of most rows.
            const float edge = across < 1e-6f ? -1.0f : (reach - along) / across;
            const int half = edge <= -1 ? p.fullWidth / 2 : static_cast<int>(std::acos(std::min(edge, 1.0f)) * perRadian) + 2;
            const int first = static_cast<int>(middle) - half, count = std::min(2 * half + 1, p.fullWidth);
            uint8_t* const row = p.px(0, y);
            for (int i = 0; i < count; ++i) {
                int x = first + i;
                if (x < 0) x += p.fullWidth;
                else if (x >= p.fullWidth) x -= p.fullWidth;
                uint8_t* out = row + x * 4;
                const float d[3] = {p.sines[x] * cp, p.cosines[x] * cp, sp};
                float c[3];
                inverse.apply(d, c);
                if (-c[2] < reach) continue;
                const float k = f.f / -c[2];
                const float u = hw + k * c[0] - 0.5f, v = hh - k * c[1] - 0.5f;
                if (u < 0 || v < 0 || u >= static_cast<float>(f.w - 1) || v >= static_cast<float>(f.h - 1)) continue;
                // 1 in the middle of the frame and 0 at its nearest edge.
                const float inside = std::min(1 - std::fabs(u + 0.5f - hw) / hw, 1 - std::fabs(v + 0.5f - hh) / hh);
                const int mine = 1 + static_cast<int>(inside * scale);
                const int theirs = out[3];
                // The frame that sees a point more centrally wins, with a short soft seam. Plain averaging
                // would show everything that moved between two frames twice.
                const float share = theirs == 0 ? 1.0f : std::clamp(0.5f + static_cast<float>(mine - theirs) / 36.0f, 0.0f, 1.0f);
                if (share <= 0) continue;
                const int iu = static_cast<int>(u), iv = static_cast<int>(v);
                const float tu = u - static_cast<float>(iu), tv = v - static_cast<float>(iv);
                const uint8_t* a = f.data + static_cast<size_t>(iv) * f.stride + iu * 4;
                const uint8_t* b = a + f.stride;
                for (int ch = 0; ch < 3; ++ch) {
                    const float top = static_cast<float>(a[ch]) * (1 - tu) + static_cast<float>(a[ch + 4]) * tu;
                    const float low = static_cast<float>(b[ch]) * (1 - tu) + static_cast<float>(b[ch + 4]) * tu;
                    const float now = std::min(255.0f, (top * (1 - tv) + low * tv) * gain);
                    out[ch] = static_cast<uint8_t>(static_cast<float>(out[ch]) * (1 - share) + now * share + 0.5f);
                }
                out[3] = static_cast<uint8_t>(std::max(mine, theirs));
            }
        }
    });
}

// The picture of [b] as a camera would see it that is turned by [turn] against it. [turn] takes the new camera's rays to b's.
Grey seenFrom(const Grey& b, const Mat& turn, float f) {
    Grey o{b.w, b.h, std::vector<float>(b.v.size(), -1)};
    const float cx = static_cast<float>(b.w) / 2, cy = static_cast<float>(b.h) / 2;
    for (int y = 0; y < o.h; ++y)
        for (int x = 0; x < o.w; ++x) {
            const float ray[3] = {(static_cast<float>(x) + 0.5f - cx) / f, -(static_cast<float>(y) + 0.5f - cy) / f, -1};
            float d[3];
            turn.apply(ray, d);
            if (d[2] > -0.1f) continue;
            const float px = cx + f * d[0] / -d[2] - 0.5f, py = cy - f * d[1] / -d[2] - 0.5f;
            if (px < 0 || py < 0 || px >= static_cast<float>(b.w - 1) || py >= static_cast<float>(b.h - 1)) continue;
            const int ix = static_cast<int>(px), iy = static_cast<int>(py);
            const float tx = px - static_cast<float>(ix), ty = py - static_cast<float>(iy);
            o.v[static_cast<size_t>(y) * o.w + x] =
                (b.at(ix, iy) * (1 - tx) + b.at(ix + 1, iy) * tx) * (1 - ty) + (b.at(ix, iy + 1) * (1 - tx) + b.at(ix + 1, iy + 1) * tx) * ty;
        }
    return o;
}

// One thing two overlapping frames say: in world axes, how much further [a] has to turn than [b] does.
struct Link {
    int a, b;
    float turn[3] = {0, 0, 0}, light = 0, weight = 0;
    float felt = 0, shown = 0;  // How far apart they are by the gyroscope, and by the picture along the same axis.
};

void measureLinks(const std::vector<Kept>& k, std::vector<Link>& links, float focalScale, int finest) {
    inBands(static_cast<int>(links.size()), [&](int from, int to) {
        for (int n = from; n < to; ++n) {
            Link& l = links[n];
            l.weight = 0;
            const Kept &a = k[l.a], &b = k[l.b];
            const float f = a.focal * focalScale * static_cast<float>(a.small.w) / static_cast<float>(a.w);
            const Grey expected = seenFrom(b.small, b.r.transposed() * a.r, f);
            std::vector<Grey> seen{a.small}, want{expected};
            while (seen.size() < 3) seen.push_back(halved(seen.back())), want.push_back(halved(want.back()));
            Fit none, fit;
            refine(seen[finest], want[finest], f / static_cast<float>(1 << finest), 1, none, true);
            if (none.used < seen[finest].w * seen[finest].h / 8) continue;
            for (int level = 2; level >= finest; --level) refine(seen[level], want[level], f / static_cast<float>(1 << level), 10, fit, true);
            const float angle = std::sqrt(fit.w[0] * fit.w[0] + fit.w[1] * fit.w[1] + fit.w[2] * fit.w[2]);
            if (angle > 0.16f || fit.used < none.used / 2 || fit.error > none.error * 1.01f || fit.error > 14) continue;
            const Mat corrected = a.r * rotation(fit.w).transposed();
            turnVector(corrected * a.r.transposed(), l.turn);
            l.light = std::log(std::clamp(fit.gain + fit.bias / 110, 0.6f, 1.6f));
            l.weight = static_cast<float>(fit.used) / static_cast<float>(seen[finest].w * seen[finest].h) / (1 + fit.error / 4);
            float g[3], s[3];
            turnVector(b.sensor.transposed() * a.sensor, g);
            turnVector(b.r.transposed() * corrected, s);
            l.felt = std::sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]);
            l.shown = l.felt < 1e-4f ? 0 : (g[0] * s[0] + g[1] * s[1] + g[2] * s[2]) / l.felt;
        }
    });
}

// Lines all frames up with each other at once. Doing it one by one lets small errors add up, and then the
// circle does not close. Returns the focal length as a multiple of what the frames came with.
float settle(std::vector<Kept>& k, float focalScale) {
    const int n = static_cast<int>(k.size());
    if (n < 2) return focalScale;
    auto forward = [&](int i, int j) {
        const Mat &a = k[i].r, &b = k[j].r;
        return a.m[2] * b.m[2] + a.m[5] * b.m[5] + a.m[8] * b.m[8];
    };
    const float narrow = std::atan(static_cast<float>(std::min(k[0].w, k[0].h)) / 2 / (k[0].focal * focalScale)) * 2;
    // Start again from the gyroscope, which is a little wrong everywhere and never far wrong.
    for (auto& f : k) f.r = f.sensor;
    std::vector<Link> links;
    for (int i = 1; i < n; ++i) {
        std::vector<std::pair<float, int>> near;
        for (int j = 0; j < i; ++j)
            if (const float c = forward(i, j); c > std::cos(narrow * 0.62f)) near.emplace_back(c, j);
        // The one before, the closest ones, and some further away, which hold the whole together.
        std::sort(near.rbegin(), near.rend());
        std::vector<int> chosen{i - 1};
        for (size_t m = 0; m < near.size() && chosen.size() < 7; m += std::max<size_t>(1, near.size() / 6))
            if (near[m].second != i - 1) chosen.push_back(near[m].second);
        for (int j : chosen) links.push_back({i, j});
    }
    for (int round = 0; round < 4; ++round) {
        // Half the detail finds the way. Only the last round needs all of it.
        measureLinks(k, links, focalScale, round < 3 ? 1 : 0);
        if (round < 2) {
            // How much longer or shorter each step looks than the gyroscope felt it is the error of the lens.
            std::vector<float> ratio;
            for (const Link& l : links)
                if (l.weight > 0 && l.felt > 0.05f) ratio.push_back(l.shown / l.felt);
            if (ratio.size() >= 6) {
                std::nth_element(ratio.begin(), ratio.begin() + static_cast<long>(ratio.size() / 2), ratio.end());
                focalScale = std::clamp(focalScale * ratio[ratio.size() / 2], 0.8f, 1.25f);
            }
            if (round == 0) continue;
        }
        std::vector<float> w(static_cast<size_t>(n) * 3, 0), light(n, 0), trust(links.size(), 1);
        for (int outer = 0; outer < 4; ++outer) {
            for (int sweep = 0; sweep < 150; ++sweep) {
                std::vector<float> top(static_cast<size_t>(n) * 4, 0), sum(n, 0);
                for (size_t m = 0; m < links.size(); ++m) {
                    const Link& l = links[m];
                    const float q = l.weight * trust[m];
                    if (q <= 0) continue;
                    for (int c = 0; c < 3; ++c) {
                        top[l.a * 4 + c] += q * (w[l.b * 3 + c] + l.turn[c]);
                        top[l.b * 4 + c] += q * (w[l.a * 3 + c] - l.turn[c]);
                    }
                    top[l.a * 4 + 3] += q * (light[l.b] + l.light);
                    top[l.b * 4 + 3] += q * (light[l.a] - l.light);
                    sum[l.a] += q;
                    sum[l.b] += q;
                }
                for (int i = 0; i < n; ++i) {
                    // A thread to the gyroscope, so that a frame of a blank wall stays where it was felt.
                    const float s = sum[i] + 0.004f;
                    for (int c = 0; c < 3; ++c) w[i * 3 + c] += 0.9f * (top[i * 4 + c] / s - w[i * 3 + c]);
                    light[i] += 0.9f * (top[i * 4 + 3] / (sum[i] + 0.02f) - light[i]);
                }
            }
            // Links that disagree with all the others were false matches.
            for (size_t m = 0; m < links.size(); ++m) {
                const Link& l = links[m];
                float off = 0;
                for (int c = 0; c < 3; ++c) off += std::pow(w[l.a * 3 + c] - w[l.b * 3 + c] - l.turn[c], 2.0f);
                trust[m] = 1 / (1 + off / (0.006f * 0.006f));
            }
        }
        for (int i = 0; i < n; ++i) {
            k[i].r = rotation(&w[static_cast<size_t>(i) * 3]) * k[i].r;
            k[i].gain = std::exp(std::clamp(light[i], -0.35f, 0.35f));
        }
    }
    return focalScale;
}

// How alike two frames look, -1 to 1, when [turn] takes the second camera's rays to the first and both have focal length f.
float likeness(const Grey& a, const Grey& b, const Mat& turn, float f) {
    const float cx = static_cast<float>(a.w) / 2, cy = static_cast<float>(a.h) / 2;
    double n = 0, sa = 0, sb = 0, saa = 0, sbb = 0, sab = 0;
    for (int y = 0; y < b.h; ++y)
        for (int x = 0; x < b.w; ++x) {
            const float ray[3] = {(static_cast<float>(x) + 0.5f - cx) / f, -(static_cast<float>(y) + 0.5f - cy) / f, -1};
            float d[3];
            turn.apply(ray, d);
            if (d[2] > -0.1f) continue;
            const float px = cx + f * d[0] / -d[2] - 0.5f, py = cy - f * d[1] / -d[2] - 0.5f;
            if (px < 0 || py < 0 || px >= static_cast<float>(a.w - 1) || py >= static_cast<float>(a.h - 1)) continue;
            const int ix = static_cast<int>(px), iy = static_cast<int>(py);
            const float tx = px - static_cast<float>(ix), ty = py - static_cast<float>(iy);
            const double u = (a.at(ix, iy) * (1 - tx) + a.at(ix + 1, iy) * tx) * (1 - ty) + (a.at(ix, iy + 1) * (1 - tx) + a.at(ix + 1, iy + 1) * tx) * ty;
            const double v = b.at(x, y);
            n += 1, sa += u, sb += v, saa += u * u, sbb += v * v, sab += u * v;
        }
    if (n < b.w * b.h * 0.25) return -1;
    const double va = saa / n - sa * sa / n / n, vb = sbb / n - sb * sb / n / n;
    return va < 4 || vb < 4 ? 0 : static_cast<float>((sab / n - sa * sb / n / n) / std::sqrt(va * vb));
}

}  // namespace

#define FN(name) Java_io_github_yada912_decam_engine_capture_NativePano_##name

extern "C" JNIEXPORT jlong JNICALL FN(create)(JNIEnv* env, jobject, jobject bitmap, jint top) {
    auto* p = new (std::nothrow) Pano;
    if (p && !p->use(env, bitmap, top)) {
        delete p;
        p = nullptr;
    }
    return reinterpret_cast<jlong>(p);
}

// Adds one upright RGBA frame. [matrix] is phone-to-canvas, row by row.
// [out] receives: correction in degrees, brightness gain, error before, error after, focal scale.
extern "C" JNIEXPORT jboolean JNICALL FN(add)(
    JNIEnv* env, jobject, jlong handle, jobject buffer, jint width, jint height, jint stride, jfloat focal, jfloatArray matrix, jfloat quality, jfloatArray out) {
    auto* p = reinterpret_cast<Pano*>(handle);
    const auto* data = static_cast<const uint8_t*>(env->GetDirectBufferAddress(buffer));
    if (!p || !data || width < 64 || height < 64 || stride < width * 4 || focal < 10) return JNI_FALSE;
    if (env->GetDirectBufferCapacity(buffer) < static_cast<jlong>(stride) * (height - 1) + width * 4) return JNI_FALSE;
    if (env->GetArrayLength(matrix) != 9 || env->GetArrayLength(out) != 5) return JNI_FALSE;
    Mat sensor{};
    env->GetFloatArrayRegion(matrix, 0, 9, sensor.m);
    Frame f{data, width, height, stride, focal * p->focalScale};
    Mat r = p->drift * sensor;
    float report[5] = {0, 1, 0, 0, p->focalScale};
    if (p->frames > 0) {
        const int step = std::max(1, std::max(width, height) / 360);
        std::vector<Grey> seen{shrink(f, step)}, expected{predict(*p, f, r, step)};
        while (seen.size() < 4 && std::min(seen.back().w, seen.back().h) > 48) {
            seen.push_back(halved(seen.back()));
            expected.push_back(halved(expected.back()));
        }
        Fit none;
        refine(seen[0], expected[0], f.f / static_cast<float>(step), 1, none);
        Fit fit;
        for (int level = static_cast<int>(seen.size()) - 1; level >= 0; --level)
            refine(seen[level], expected[level], f.f / static_cast<float>(step << level), level == 0 ? 8 : 14, fit);
        const float angle = std::sqrt(fit.w[0] * fit.w[0] + fit.w[1] * fit.w[1] + fit.w[2] * fit.w[2]);
        const bool enough = none.used > seen[0].w * seen[0].h / 12 && fit.used > none.used / 2;
        // A correction larger than a gyroscope can be wrong by, or one that does not help, is a false match.
        if (enough && angle < 0.09f && fit.error < none.error * 0.98f) {
            const Mat corrected = r * rotation(fit.w).transposed();
            p->drift = corrected * sensor.transposed();
            r = corrected;
            // The phone's focal length is off by a few percent, and by more once the lens focuses close. Then every
            // step looks longer or shorter in the picture than the gyroscope felt it. Drift is far smaller than that.
            float felt[3], shown[3];
            turnVector(p->lastSensor.transposed() * sensor, felt);
            turnVector(p->lastAligned.transposed() * r, shown);
            // A jump to another ring of a sphere says little, because its neighbours already hold the frame in place.
            if (felt[0] * felt[0] + felt[1] * felt[1] + felt[2] * felt[2] < 0.6f) {
                double both = 0, square = 0;
                for (int i = 0; i < 3; ++i) {
                    p->felt[i] += felt[i] * 180 / kPi;
                    p->shown[i] += shown[i] * 180 / kPi * p->focalScale;
                    both += p->felt[i] * p->shown[i];
                    square += p->felt[i] * p->felt[i];
                }
                // Starts at the phone's own value and trusts the measurement more as the turn grows.
                constexpr double kPrior = 20 * 20;
                p->focalScale = std::clamp(static_cast<float>((both + kPrior) / (square + kPrior)), 0.85f, 1.18f);
            }
            report[0] = angle * 180 / kPi;
            report[1] = std::clamp(fit.gain, 0.85f, 1.18f);
        }
        report[2] = none.error;
        report[3] = fit.error;
        report[4] = p->focalScale;
    }
    blend(*p, f, r, report[1], std::clamp(quality, 0.1f, 1.0f));
    p->lastSensor = sensor;
    p->lastAligned = r;
    ++p->frames;
    const int tiny = std::max(1, std::max(width, height) / 160);
    p->kept.push_back({sensor, r, shrink(f, tiny), focal, quality, report[1], width, height});
    env->SetFloatArrayRegion(out, 0, 5, report);
    return JNI_TRUE;
}

// Lines everything up. After this the frames are drawn again with [redraw], on a canvas of any size. Returns the focal scale.
extern "C" JNIEXPORT jfloat JNICALL FN(settle)(JNIEnv* env, jobject, jlong handle, jobject canvas, jint top) {
    auto* p = reinterpret_cast<Pano*>(handle);
    if (!p || !p->use(env, canvas, top)) return 0;
    return p->focalScale = settle(p->kept, p->focalScale);
}

// Draws frame number [index] where settle() put it. [bitmap] may be wider than the frame.
extern "C" JNIEXPORT jboolean JNICALL FN(redraw)(JNIEnv* env, jobject, jlong handle, jint index, jobject bitmap) {
    auto* p = reinterpret_cast<Pano*>(handle);
    if (!p || index < 0 || index >= static_cast<jint>(p->kept.size())) return JNI_FALSE;
    const Kept& k = p->kept[index];
    Locked b(env, bitmap);
    if (!b.pixels || static_cast<int>(b.info.width) < k.w || static_cast<int>(b.info.height) < k.h) return JNI_FALSE;
    blend(*p, {b.pixels, k.w, k.h, static_cast<int>(b.info.stride), k.focal * p->focalScale}, k.r, k.gain, k.quality);
    return JNI_TRUE;
}

// Which part of the canvas holds a picture: first column, width, first row, height, covered share in 1/1000.
extern "C" JNIEXPORT jboolean JNICALL FN(bounds)(JNIEnv* env, jobject, jlong handle, jintArray out) {
    auto* p = reinterpret_cast<Pano*>(handle);
    if (!p || p->frames == 0 || env->GetArrayLength(out) != 5) return JNI_FALSE;
    const int w = p->fullWidth;
    std::vector<int> columns(w);
    int64_t covered = 0;
    for (int y = 0; y < p->height; ++y) {
        const uint8_t* row = p->px(0, y);
        for (int x = 0; x < w; ++x) columns[x] += row[x * 4 + 3] != 0;
    }
    int most = 0;
    for (int x = 0; x < w; ++x) {
        covered += columns[x];
        most = std::max(most, columns[x]);
    }
    // The longest empty run of columns is what was not swept. The picture is everything else, and may cross the seam.
    int gapStart = 0, gap = 0, run = 0;
    for (int i = 0; i < 2 * w; ++i) {
        run = columns[i % w] < most * 3 / 4 ? std::min(run + 1, w) : 0;
        if (run > gap) {
            gap = run;
            gapStart = i - run + 1;
        }
    }
    const int first = gap == 0 ? 0 : (gapStart + gap) % w, width = std::max(1, w - gap);
    // Then the tallest block of rows with no hole in it.
    int bestTop = 0, bestRows = 0, top = 0;
    for (int y = 0; y <= p->height; ++y) {
        bool full = y < p->height;
        for (int i = 0; full && i < width; i += 2) full = p->px((first + i) % w, y)[3] != 0;
        if (full) continue;
        if (y - top > bestRows) {
            bestRows = y - top;
            bestTop = top;
        }
        top = y + 1;
    }
    const jint result[5] = {first, width, bestTop, bestRows, static_cast<jint>(covered * 1000 / (static_cast<int64_t>(w) * p->height))};
    env->SetIntArrayRegion(out, 0, 5, result);
    return JNI_TRUE;
}

// Draws part of the canvas into a bitmap of any size, wrapping round at the seam. Used for the preview and the file.
extern "C" JNIEXPORT jboolean JNICALL FN(read)(
    JNIEnv* env, jobject, jlong handle, jobject bitmap, jint left, jint top, jint spanX, jint spanY) {
    auto* p = reinterpret_cast<Pano*>(handle);
    Locked b(env, bitmap);
    if (!p || !b.pixels || spanX < 1 || spanY < 1 || left < 0 || top < 0 || top + spanY > p->height) return JNI_FALSE;
    const int width = static_cast<int>(b.info.width), height = static_cast<int>(b.info.height);
    inBands(height, [&](int from, int until) {
        for (int y = from; y < until; ++y) {
            const int sy = top + static_cast<int>(static_cast<int64_t>(y) * spanY / height);
            uint8_t* o = b.row(y);
            for (int x = 0; x < width; ++x, o += 4) {
                const uint8_t* c = p->px((left + static_cast<int>(static_cast<int64_t>(x) * spanX / width)) % p->fullWidth, sy);
                o[0] = c[0];
                o[1] = c[1];
                o[2] = c[2];
                o[3] = 255;
            }
        }
    });
    return JNI_TRUE;
}

// Finds the real focal length from two frames and the turn between them, because phones may report a wrong one.
// Returns it as a multiple of [focal], or 1 when the picture does not settle the matter.
extern "C" JNIEXPORT jfloat JNICALL FN(measure)(
    JNIEnv* env, jobject, jobject first, jobject second, jint width, jint height, jint stride, jfloat focal, jfloatArray turn) {
    const auto* a = static_cast<const uint8_t*>(env->GetDirectBufferAddress(first));
    const auto* b = static_cast<const uint8_t*>(env->GetDirectBufferAddress(second));
    const jlong size = static_cast<jlong>(stride) * (height - 1) + width * 4;
    if (!a || !b || width < 64 || height < 64 || stride < width * 4 || focal < 10 || env->GetArrayLength(turn) != 9) return 1;
    if (env->GetDirectBufferCapacity(first) < size || env->GetDirectBufferCapacity(second) < size) return 1;
    Mat r{};
    env->GetFloatArrayRegion(turn, 0, 9, r.m);
    const int step = std::max(1, std::max(width, height) / 180);
    const Grey ga = shrink({a, width, height, stride, focal}, step), gb = shrink({b, width, height, stride, focal}, step);
    const float f = focal / static_cast<float>(step);
    float best = 1, score = likeness(ga, gb, r, f);
    const float claimed = score;
    for (int i = -33; i <= 33; ++i) {
        const float scale = std::exp(static_cast<float>(i) * 0.03f);  // About 0.37 to 2.7.
        const float s = likeness(ga, gb, r, f * scale);
        if (s > score) best = scale, score = s;
    }
    const float middle = best;
    for (int i = -3; i <= 3; ++i) {
        const float scale = middle * (1 + static_cast<float>(i) * 0.007f), s = likeness(ga, gb, r, f * scale);
        if (s > score) best = scale, score = s;
    }
    return score > 0.6f && score > claimed + 0.02f ? best : 1.0f;
}

// How alike two frames look for each of several turns between them, nine numbers a turn. The caller picks the best.
extern "C" JNIEXPORT jboolean JNICALL FN(compare)(
    JNIEnv* env, jobject, jobject first, jobject second, jint width, jint height, jint stride, jfloat focal, jfloatArray turns, jfloatArray scores) {
    const auto* a = static_cast<const uint8_t*>(env->GetDirectBufferAddress(first));
    const auto* b = static_cast<const uint8_t*>(env->GetDirectBufferAddress(second));
    const jlong size = static_cast<jlong>(stride) * (height - 1) + width * 4;
    const int count = env->GetArrayLength(scores);
    if (!a || !b || width < 64 || height < 64 || stride < width * 4 || focal < 10 || env->GetArrayLength(turns) != count * 9) return JNI_FALSE;
    if (env->GetDirectBufferCapacity(first) < size || env->GetDirectBufferCapacity(second) < size) return JNI_FALSE;
    const int step = std::max(1, std::max(width, height) / 180);
    const Grey ga = shrink({a, width, height, stride, focal}, step), gb = shrink({b, width, height, stride, focal}, step);
    for (int i = 0; i < count; ++i) {
        Mat r{};
        env->GetFloatArrayRegion(turns, i * 9, 9, r.m);
        const float s = likeness(ga, gb, r, focal / static_cast<float>(step));
        env->SetFloatArrayRegion(scores, i, 1, &s);
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL FN(destroy)(JNIEnv* env, jobject, jlong handle) {
    auto* p = reinterpret_cast<Pano*>(handle);
    if (!p) return;
    p->release(env);
    delete p;
}
