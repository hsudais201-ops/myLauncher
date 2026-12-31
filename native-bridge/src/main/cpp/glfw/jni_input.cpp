// JNI for dev.mclauncher.bridge.GameInput. Android only.
#include <android/native_window_jni.h>
#include <jni.h>

#include "host.h"

#define GAME_INPUT(type, name) \
    extern "C" JNIEXPORT type JNICALL Java_dev_mclauncher_bridge_GameInput_##name

GAME_INPUT(void, setSurface)(JNIEnv* env, jobject, jobject surface, jint width, jint height) {
    ANativeWindow* window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    mclSetSurface(window, width, height);
    if (window) ANativeWindow_release(window);  // the GLFW layer holds its own reference
}
GAME_INPUT(void, key)(JNIEnv*, jobject, jint key, jboolean down) { mclKey(key, down); }
GAME_INPUT(void, text)(JNIEnv*, jobject, jint codepoint) { mclText(static_cast<unsigned>(codepoint)); }
GAME_INPUT(void, mouseButton)(JNIEnv*, jobject, jint button, jboolean down) { mclMouseButton(button, down); }
GAME_INPUT(void, cursorPos)(JNIEnv*, jobject, jfloat x, jfloat y) { mclCursorPos(x, y); }
GAME_INPUT(void, cursorDelta)(JNIEnv*, jobject, jfloat dx, jfloat dy) { mclCursorDelta(dx, dy); }
GAME_INPUT(void, scroll)(JNIEnv*, jobject, jfloat dx, jfloat dy) { mclScroll(dx, dy); }
GAME_INPUT(void, requestClose)(JNIEnv*, jobject) { mclRequestClose(); }
GAME_INPUT(jboolean, cursorGrabbed)(JNIEnv*, jobject) { return mclCursorGrabbed() != 0; }
GAME_INPUT(jint, frames)(JNIEnv*, jobject) { return mclFrameCount(); }
GAME_INPUT(jint, runSelfTest)(JNIEnv*, jobject) { return mclSelfTest(); }
