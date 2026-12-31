#include <jni.h>
#include <string>
#include <fstream>
#include <cstdint>
#include <android/log.h>

#define LOG_TAG "Win11Core"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

// Mouse aur Keyboard ka state track karne ke liye
static float g_mouseX = 0.0f;
static float g_mouseY = 0.0f;

extern "C" JNIEXPORT jstring JNICALL
Java_com_king_win11_MainActivity_inspectPeFile(
        JNIEnv* env,
        jobject /* this */,
        jstring filePath) {
    const char* path = env->GetStringUTFChars(filePath, nullptr);
    std::ifstream file(path, std::ios::binary);
    std::string result;

    if (!file.is_open()) {
        result = "Error: File open nahi ho payi.";
    } else {
        uint16_t mz = 0;
        file.read(reinterpret_cast<char*>(&mz), sizeof(mz));
        if (mz == 0x5A4D) { // "MZ" signature
            result = "Valid Windows PE (.exe/.dll) file mil gayi!";
        } else {
            result = "Yeh valid Windows PE file nahi hai.";
        }
        file.close();
    }

    env->ReleaseStringUTFChars(filePath, path);
    return env->NewStringUTF(result.c_str());
}

// Touch / Mouse Events ko Kotlin se lene ke liye
extern "C" JNIEXPORT void JNICALL
Java_com_king_win11_InputBridge_nativeSendMouseEvent(
        JNIEnv* env,
        jobject /* this */,
        jint action,   // 0=Move, 1=LeftDown, 2=LeftUp, 3=RightClick, 4=Scroll
        jfloat x,
        jfloat y,
        jfloat scrollDelta) {
    g_mouseX = x;
    g_mouseY = y;
    LOGI("Mouse event: action=%d x=%.1f y=%.1f scroll=%.1f", action, x, y, scrollDelta);
    // Aage चलकर yahan se Windows NT input queue mein event inject hoga
}

// Keyboard key press ko Kotlin se lene ke liye
extern "C" JNIEXPORT void JNICALL
Java_com_king_win11_InputBridge_nativeSendKeyEvent(
        JNIEnv* env,
        jobject /* this */,
        jint keyCode,
        jboolean isDown) {
    LOGI("Key event: code=%d down=%d", keyCode, isDown ? 1 : 0);
}
