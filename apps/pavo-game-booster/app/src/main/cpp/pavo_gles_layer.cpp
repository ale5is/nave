#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/log.h>
#include <atomic>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_map>

namespace {
using PfnGetNextLayerProcAddress = void* (*)(void*, const char*);
using EglFuncPointer = void (*)(void);

std::unordered_map<std::string, EglFuncPointer> g_next;
std::mutex g_mutex;
std::atomic<unsigned int> g_tex_image_calls{0};
std::atomic<unsigned int> g_compressed_calls{0};

template <typename T>
T next_function(const char* name) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto it = g_next.find(name);
    if (it == g_next.end()) return nullptr;
    return reinterpret_cast<T>(it->second);
}

void GL_APIENTRY pavo_glTexImage2D(GLenum target, GLint level, GLint internalformat,
                                GLsizei width, GLsizei height, GLint border,
                                GLenum format, GLenum type, const void* pixels) {
    using Fn = void (GL_APIENTRY *)(GLenum, GLint, GLint, GLsizei, GLsizei, GLint,
                                 GLenum, GLenum, const void*);
    const Fn next = next_function<Fn>("glTexImage2D");
    if (!next) return;
    const unsigned int call = ++g_tex_image_calls;
    if (call <= 8) {
        __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                "glTexImage2D #%u target=0x%x level=%d size=%dx%d format=0x%x type=0x%x data=%s",
                call, target, level, width, height, format, type, pixels ? "yes" : "null");
    }
    next(target, level, internalformat, width, height, border, format, type, pixels);
}

void GL_APIENTRY pavo_glCompressedTexImage2D(GLenum target, GLint level, GLenum internalformat,
                                          GLsizei width, GLsizei height, GLint border,
                                          GLsizei imageSize, const void* data) {
    using Fn = void (GL_APIENTRY *)(GLenum, GLint, GLenum, GLsizei, GLsizei, GLint,
                                 GLsizei, const void*);
    const Fn next = next_function<Fn>("glCompressedTexImage2D");
    if (!next) return;
    const unsigned int call = ++g_compressed_calls;
    if (call <= 8) {
        __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                "glCompressedTexImage2D #%u target=0x%x level=%d size=%dx%d format=0x%x bytes=%d",
                call, target, level, width, height, internalformat, imageSize);
    }
    next(target, level, internalformat, width, height, border, imageSize, data);
}

EglFuncPointer layer_get_proc_address(const char* name, EglFuncPointer next) {
    if (!name) return next;
    if (std::strcmp(name, "glTexImage2D") == 0) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_next[name] = next;
        return reinterpret_cast<EglFuncPointer>(pavo_glTexImage2D);
    }
    if (std::strcmp(name, "glCompressedTexImage2D") == 0) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_next[name] = next;
        return reinterpret_cast<EglFuncPointer>(pavo_glCompressedTexImage2D);
    }
    return next;
}
}

extern "C" __attribute__((visibility("default"))) EGLAPI void
AndroidGLESLayer_Initialize(void* layer_id, PfnGetNextLayerProcAddress get_next_layer_proc_address) {
    (void)layer_id;
    (void)get_next_layer_proc_address;
    __android_log_print(ANDROID_LOG_INFO, "PavoGLES", "Pavo GLES telemetry layer initialized");
}

extern "C" __attribute__((visibility("default"))) EGLAPI void*
AndroidGLESLayer_GetProcAddress(const char* func_name, EglFuncPointer next) {
    return reinterpret_cast<void*>(layer_get_proc_address(func_name, next));
}
