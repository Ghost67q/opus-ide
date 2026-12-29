#include <jni.h>
#include <string>

extern "C" JNIEXPORT jstring JNICALL
{{jniName}}(JNIEnv* env, jclass clazz) {
    std::string message = "OlÃ¡ do C++ (Clang)";
    return env->NewStringUTF(message.c_str());
}
