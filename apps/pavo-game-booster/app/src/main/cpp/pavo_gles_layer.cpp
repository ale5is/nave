#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/log.h>
#include <algorithm>
#include <sys/system_properties.h>
#include <atomic>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

namespace {
using PfnGetNextLayerProcAddress = void* (*)(void*, const char*);
using EglFuncPointer = void (*)(void);

std::unordered_map<std::string, EglFuncPointer> g_next;
std::mutex g_mutex;
std::atomic<unsigned int> g_tex_image_calls{0};
std::atomic<unsigned int> g_tex_sub_image_calls{0};
std::atomic<unsigned int> g_compressed_calls{0};
thread_local GLint g_unpack_alignment = 4;

template <typename T>
T next_function(const char* name) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto it = g_next.find(name);
    if (it == g_next.end()) return nullptr;
    return reinterpret_cast<T>(it->second);
}

float configured_scale() {
    char value[PROP_VALUE_MAX] = {};
    if (__system_property_get("debug.pavo.gles.texture_scale", value) <= 0) return 1.0f;
    const float scale = std::strtof(value, nullptr);
    if (!std::isfinite(scale) || scale < 0.5f || scale > 1.0f) return 1.0f;
    return scale;
}

bool safe_es2_client_memory() {
    using GetStringFn = const GLubyte* (GL_APIENTRY *)(GLenum);
    const GetStringFn get_string = next_function<GetStringFn>("glGetString");
    if (!get_string) return false;
    const char* version = reinterpret_cast<const char*>(get_string(GL_VERSION));
    const char* extensions = reinterpret_cast<const char*>(get_string(GL_EXTENSIONS));
    if (!version || std::strstr(version, "OpenGL ES 2.") == nullptr) return false;
    if (extensions && std::strstr(extensions, "pixel_buffer_object")) return false;
    return true;
}

GLsizei aligned_stride(GLsizei width, GLint channels, GLint alignment) {
    const GLsizei raw = width * channels;
    const GLsizei a = alignment > 0 ? alignment : 4;
    return ((raw + a - 1) / a) * a;
}

bool resize_pixels(const void* source, GLsizei width, GLsizei height, GLint channels,
                   GLint alignment, float scale, std::vector<unsigned char>& output,
                   GLsizei& new_width, GLsizei& new_height) {
    if (!source || width <= 0 || height <= 0 || (channels != 3 && channels != 4)) return false;
    new_width = static_cast<GLsizei>(std::floor(width * scale));
    new_height = static_cast<GLsizei>(std::floor(height * scale));
    if (new_width < 1 || new_height < 1 || (new_width == width && new_height == height)) return false;
    const GLsizei source_stride = aligned_stride(width, channels, alignment);
    const GLsizei target_stride = aligned_stride(new_width, channels, alignment);
    const size_t total = static_cast<size_t>(target_stride) * static_cast<size_t>(new_height);
    if (total == 0 || total > 128u * 1024u * 1024u) return false;
    output.assign(total, 0);
    const auto* input = static_cast<const unsigned char*>(source);
    for (GLsizei y = 0; y < new_height; ++y) {
        const GLsizei sy = std::min(height - 1, static_cast<GLsizei>(y / scale));
        const unsigned char* src_row = input + static_cast<size_t>(sy) * source_stride;
        unsigned char* dst_row = output.data() + static_cast<size_t>(y) * target_stride;
        for (GLsizei x = 0; x < new_width; ++x) {
            const GLsizei sx = std::min(width - 1, static_cast<GLsizei>(x / scale));
            std::memcpy(dst_row + static_cast<size_t>(x) * channels,
                        src_row + static_cast<size_t>(sx) * channels,
                        static_cast<size_t>(channels));
        }
    }
    return true;
}

void GL_APIENTRY pavo_glPixelStorei(GLenum pname, GLint param) {
    using Fn = void (GL_APIENTRY *)(GLenum, GLint);
    const Fn next = next_function<Fn>("glPixelStorei");
    if (!next) return;
    if (pname == GL_UNPACK_ALIGNMENT && (param == 1 || param == 2 || param == 4 || param == 8)) {
        g_unpack_alignment = param;
    }
    next(pname, param);
}

void GL_APIENTRY pavo_glTexImage2D(GLenum target, GLint level, GLint internalformat,
                                   GLsizei width, GLsizei height, GLint border,
                                   GLenum format, GLenum type, const void* pixels) {
    using Fn = void (GL_APIENTRY *)(GLenum, GLint, GLint, GLsizei, GLsizei, GLint,
                                    GLenum, GLenum, const void*);
    const Fn next = next_function<Fn>("glTexImage2D");
    if (!next) return;
    const unsigned int call = ++g_tex_image_calls;
    const GLint channels = format == GL_RGBA ? 4 : (format == GL_RGB ? 3 : 0);
    const float scale = configured_scale();
    if (scale < 0.999f && border == 0 && type == GL_UNSIGNED_BYTE && channels != 0
            && safe_es2_client_memory()) {
        const GLsizei new_width = std::max<GLsizei>(1, static_cast<GLsizei>(std::floor(width * scale)));
        const GLsizei new_height = std::max<GLsizei>(1, static_cast<GLsizei>(std::floor(height * scale)));
        if (new_width < width || new_height < height) {
            if (!pixels) {
                next(target, level, internalformat, new_width, new_height, border, format, type, nullptr);
                return;
            }
            std::vector<unsigned char> resized;
            GLsizei actual_width = width;
            GLsizei actual_height = height;
            if (resize_pixels(pixels, width, height, channels, g_unpack_alignment,
                              scale, resized, actual_width, actual_height)) {
                if (call <= 8) {
                    __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                            "texture downscale %dx%d -> %dx%d factor=%.2f",
                            width, height, actual_width, actual_height, scale);
                }
                next(target, level, internalformat, actual_width, actual_height, border,
                     format, type, resized.data());
                return;
            }
        }
    }
    if (call <= 8) {
        __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                "glTexImage2D #%u target=0x%x level=%d size=%dx%d format=0x%x type=0x%x data=%s",
                call, target, level, width, height, format, type, pixels ? "yes" : "null");
    }
    next(target, level, internalformat, width, height, border, format, type, pixels);
}

void GL_APIENTRY pavo_glTexSubImage2D(GLenum target, GLint level, GLint xoffset, GLint yoffset,
                                      GLsizei width, GLsizei height, GLenum format,
                                      GLenum type, const void* pixels) {
    using Fn = void (GL_APIENTRY *)(GLenum, GLint, GLint, GLint, GLsizei, GLsizei,
                                    GLenum, GLenum, const void*);
    const Fn next = next_function<Fn>("glTexSubImage2D");
    if (!next) return;
    const unsigned int call = ++g_tex_sub_image_calls;
    const GLint channels = format == GL_RGBA ? 4 : (format == GL_RGB ? 3 : 0);
    const float scale = configured_scale();
    if (scale < 0.999f && type == GL_UNSIGNED_BYTE && channels != 0
            && safe_es2_client_memory()) {
        const GLint new_x = static_cast<GLint>(std::floor(xoffset * scale));
        const GLint new_y = static_cast<GLint>(std::floor(yoffset * scale));
        const GLsizei new_width = std::max<GLsizei>(1,
                static_cast<GLsizei>(std::floor((xoffset + width) * scale)) - new_x);
        const GLsizei new_height = std::max<GLsizei>(1,
                static_cast<GLsizei>(std::floor((yoffset + height) * scale)) - new_y);
        if (new_width < width || new_height < height || new_x != xoffset || new_y != yoffset) {
            if (!pixels) {
                next(target, level, new_x, new_y, new_width, new_height, format, type, nullptr);
                return;
            }
            std::vector<unsigned char> resized;
            GLsizei actual_width = width;
            GLsizei actual_height = height;
            if (resize_pixels(pixels, width, height, channels, g_unpack_alignment,
                              scale, resized, actual_width, actual_height)) {
                next(target, level, new_x, new_y, actual_width, actual_height,
                     format, type, resized.data());
                return;
            }
            if (new_width == width && new_height == height) {
                next(target, level, new_x, new_y, width, height, format, type, pixels);
                return;
            }
        }
    }
    if (call <= 8) {
        __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                "glTexSubImage2D #%u level=%d offset=%d,%d size=%dx%d",
                call, level, xoffset, yoffset, width, height);
    }
    next(target, level, xoffset, yoffset, width, height, format, type, pixels);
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
                "glCompressedTexImage2D #%u target=0x%x level=%d size=%dx%d format=0x%x bytes=%d (passthrough)",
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
    if (std::strcmp(name, "glTexSubImage2D") == 0) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_next[name] = next;
        return reinterpret_cast<EglFuncPointer>(pavo_glTexSubImage2D);
    }
    if (std::strcmp(name, "glCompressedTexImage2D") == 0) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_next[name] = next;
        return reinterpret_cast<EglFuncPointer>(pavo_glCompressedTexImage2D);
    }
    if (std::strcmp(name, "glPixelStorei") == 0 || std::strcmp(name, "glGetString") == 0) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_next[name] = next;
        if (std::strcmp(name, "glPixelStorei") == 0) {
            return reinterpret_cast<EglFuncPointer>(pavo_glPixelStorei);
        }
    }
    return next;
}
}

extern "C" __attribute__((visibility("default"))) EGLAPI void
AndroidGLESLayer_Initialize(void* layer_id, PfnGetNextLayerProcAddress get_next_layer_proc_address) {
    (void)layer_id;
    (void)get_next_layer_proc_address;
    __android_log_print(ANDROID_LOG_INFO, "PavoGLES", "Pavo GLES texture layer initialized");
}

extern "C" __attribute__((visibility("default"))) EGLAPI void*
AndroidGLESLayer_GetProcAddress(const char* func_name, EglFuncPointer next) {
    return reinterpret_cast<void*>(layer_get_proc_address(func_name, next));
}
