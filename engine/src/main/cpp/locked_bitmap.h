#pragma once
#include <android/bitmap.h>
#include <jni.h>

#include <cstdint>

// The pixels of an RGBA bitmap for as long as this object lives. [pixels] stays null when that fails.
struct Locked {
    JNIEnv* env;
    jobject bitmap;
    AndroidBitmapInfo info{};
    uint8_t* pixels = nullptr;

    Locked(JNIEnv* e, jobject b) : env(e), bitmap(b) {
        if (AndroidBitmap_getInfo(env, bitmap, &info) != 0 || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return;
        void* p = nullptr;
        if (AndroidBitmap_lockPixels(env, bitmap, &p) == 0) pixels = static_cast<uint8_t*>(p);
    }
    ~Locked() {
        if (pixels) AndroidBitmap_unlockPixels(env, bitmap);
    }
    uint8_t* row(int y) const { return pixels + static_cast<size_t>(y) * info.stride; }
};
