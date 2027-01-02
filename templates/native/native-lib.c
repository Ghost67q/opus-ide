#include <jni.h>

JNIEXPORT jstring JNICALL
{{jniName}}(JNIEnv* env, jclass clazz) {
    return (*env)->NewStringUTF(env, "Olá! do C (Clang)");
}
