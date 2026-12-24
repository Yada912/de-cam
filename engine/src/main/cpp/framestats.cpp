// Per-frame maths on the small luma image that the GPU packs for the scanner.
// Works on direct buffers in place: no allocation and no copy unless the rows are padded.
#include <jni.h>

#include <cstdint>
#include <cstring>

namespace {

// Mean squared Laplacian over the centre of the frame. Motion blur and missed focus both remove
// fine detail first, so this drops for either. Only compare values from the same scene.
double sharpness(const uint8_t* luma, int width, int height, int stride) {
    const int x0 = width / 6 + 1, x1 = width - width / 6 - 1;
    const int y0 = height / 6 + 1, y1 = height - height / 6 - 1;
    if (x1 <= x0 || y1 <= y0) return 0.0;
    int64_t total = 0;
    int64_t rows = 0;
    // Every second row is plenty for a ranking and halves the cost.
    for (int y = y0; y < y1; y += 2) {
        const uint8_t* up = luma + (y - 1) * static_cast<ptrdiff_t>(stride);
        const uint8_t* mid = luma + y * static_cast<ptrdiff_t>(stride);
        const uint8_t* down = luma + (y + 1) * static_cast<ptrdiff_t>(stride);
        // A Laplacian is at most 1020, squared about 1e6, so a row of 4096 still fits in 32 bits.
        uint32_t row = 0;
        for (int x = x0; x < x1; ++x) {
            const int v = 4 * mid[x] - mid[x - 1] - mid[x + 1] - up[x] - down[x];
            row += static_cast<uint32_t>(v * v);
        }
        total += row;
        ++rows;
    }
    return static_cast<double>(total) / (static_cast<double>(rows) * (x1 - x0));
}

}  // namespace

extern "C" JNIEXPORT jdouble JNICALL
Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(
    JNIEnv* env, jobject, jobject buffer, jint width, jint height, jint stride) {
    const auto* data = static_cast<const uint8_t*>(env->GetDirectBufferAddress(buffer));
    if (data == nullptr || width < 8 || width > 4096 || height < 8 || stride < width) return -1.0;
    if (env->GetDirectBufferCapacity(buffer) < static_cast<jlong>(stride) * (height - 1) + width) return -1.0;
    return sharpness(data, width, height, stride);
}

// Removes row padding. Returns false instead of reading or writing out of bounds.
extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(
    JNIEnv* env, jobject, jobject src, jint srcStride, jobject dst, jint rowBytes, jint rows) {
    const auto* from = static_cast<const uint8_t*>(env->GetDirectBufferAddress(src));
    auto* to = static_cast<uint8_t*>(env->GetDirectBufferAddress(dst));
    if (from == nullptr || to == nullptr || rowBytes <= 0 || rows <= 0 || srcStride < rowBytes) return JNI_FALSE;
    if (env->GetDirectBufferCapacity(src) < static_cast<jlong>(srcStride) * (rows - 1) + rowBytes) return JNI_FALSE;
    if (env->GetDirectBufferCapacity(dst) < static_cast<jlong>(rowBytes) * rows) return JNI_FALSE;
    for (int y = 0; y < rows; ++y) {
        std::memcpy(to + static_cast<ptrdiff_t>(y) * rowBytes, from + static_cast<ptrdiff_t>(y) * srcStride, rowBytes);
    }
    return JNI_TRUE;
}

// Android YUV_420_888 (planar or semi-planar, any stride) to NV21 for the platform JPEG encoder.
extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(
    JNIEnv* env, jobject, jobject yBuf, jint yStride, jobject uBuf, jobject vBuf, jint uvStride,
    jint uvPixelStride, jint width, jint height, jbyteArray out) {
    const auto* y = static_cast<const uint8_t*>(env->GetDirectBufferAddress(yBuf));
    const auto* u = static_cast<const uint8_t*>(env->GetDirectBufferAddress(uBuf));
    const auto* v = static_cast<const uint8_t*>(env->GetDirectBufferAddress(vBuf));
    if (!y || !u || !v || width <= 0 || height <= 0 || (width | height) & 1) return JNI_FALSE;
    if (yStride < width || uvPixelStride < 1) return JNI_FALSE;
    const jlong cw = width / 2, ch = height / 2;
    const jlong uvNeed = static_cast<jlong>(uvStride) * (ch - 1) + (cw - 1) * uvPixelStride + 1;
    if (env->GetDirectBufferCapacity(yBuf) < static_cast<jlong>(yStride) * (height - 1) + width) return JNI_FALSE;
    if (env->GetDirectBufferCapacity(uBuf) < uvNeed || env->GetDirectBufferCapacity(vBuf) < uvNeed) return JNI_FALSE;
    if (env->GetArrayLength(out) < static_cast<jlong>(width) * height * 3 / 2) return JNI_FALSE;
    auto* dst = static_cast<uint8_t*>(env->GetPrimitiveArrayCritical(out, nullptr));
    if (dst == nullptr) return JNI_FALSE;
    for (int r = 0; r < height; ++r) std::memcpy(dst + static_cast<ptrdiff_t>(r) * width, y + static_cast<ptrdiff_t>(r) * yStride, width);
    uint8_t* chroma = dst + static_cast<ptrdiff_t>(width) * height;
    for (jlong r = 0; r < ch; ++r) {
        const uint8_t* ur = u + r * uvStride;
        const uint8_t* vr = v + r * uvStride;
        for (jlong c = 0; c < cw; ++c) {
            *chroma++ = vr[c * uvPixelStride];
            *chroma++ = ur[c * uvPixelStride];
        }
    }
    env->ReleasePrimitiveArrayCritical(out, dst, 0);
    return JNI_TRUE;
}
