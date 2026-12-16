#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/log.h>
#include <algorithm>
#include <sys/system_properties.h>
#include <atomic>
#include <cmath>
#include <cstdint>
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
std::atomic<unsigned int> g_compressed_sub_calls{0};
std::atomic<unsigned int> g_context_info_mask{0};
std::atomic<bool> g_compressed_formats_logged{false};

template <typename T>
T next_function(const char* name) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto it = g_next.find(name);
    if (it == g_next.end()) return nullptr;
    return reinterpret_cast<T>(it->second);
}

float configured_scale() {
    // The property is set before the target game starts. Cache it once so
    // texture uploads do not perform a system-property lookup on every call.
    static std::atomic<int> cached_milli{-1};
    int value_milli = cached_milli.load(std::memory_order_acquire);
    if (value_milli < 0) {
        char value[PROP_VALUE_MAX] = {};
        int parsed_milli = 1000;
        if (__system_property_get("debug.pavo.gles.texture_scale", value) > 0) {
            char* end = nullptr;
            const float parsed = std::strtof(value, &end);
            if (end != value && *end == '\0' && std::isfinite(parsed)
                    && parsed >= 0.25f && parsed <= 1.0f) {
                parsed_milli = static_cast<int>(std::lround(parsed * 1000.0f));
            }
        }
        int expected = -1;
        cached_milli.compare_exchange_strong(expected, parsed_milli,
                std::memory_order_acq_rel, std::memory_order_acquire);
        value_milli = cached_milli.load(std::memory_order_acquire);
    }
    return static_cast<float>(value_milli) / 1000.0f;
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
    if (width <= 0 || channels <= 0) return 0;
    const int64_t raw = static_cast<int64_t>(width) * channels;
    const int64_t a = alignment > 0 ? alignment : 4;
    const int64_t stride = ((raw + a - 1) / a) * a;
    if (stride <= 0 || stride > 128ll * 1024ll * 1024ll) return 0;
    return static_cast<GLsizei>(stride);
}

bool resize_pixels(const void* source, GLsizei width, GLsizei height, GLint channels,
                   GLint alignment, float scale, GLsizei requested_width, GLsizei requested_height,
                   std::vector<unsigned char>& output, GLsizei& new_width, GLsizei& new_height,
                   GLint source_x_offset = 0, GLint source_y_offset = 0,
                   GLint target_x_offset = 0, GLint target_y_offset = 0) {
    if (!source || width <= 0 || height <= 0 || (channels != 3 && channels != 4)) return false;
    new_width = requested_width;
    new_height = requested_height;
    if (new_width < 1 || new_height < 1 || (new_width == width && new_height == height
            && source_x_offset == target_x_offset && source_y_offset == target_y_offset)) return false;
    const GLsizei source_stride = aligned_stride(width, channels, alignment);
    const GLsizei target_stride = aligned_stride(new_width, channels, alignment);
    if (source_stride <= 0 || target_stride <= 0) return false;
    const size_t max_bytes = 128u * 1024u * 1024u;
    if (static_cast<size_t>(new_height) > max_bytes / static_cast<size_t>(target_stride)
            || static_cast<size_t>(height) > max_bytes / static_cast<size_t>(source_stride)) return false;
    const size_t total = static_cast<size_t>(target_stride) * static_cast<size_t>(new_height);
    const size_t source_total = static_cast<size_t>(source_stride) * static_cast<size_t>(height);
    if (total == 0 || total > max_bytes || source_total == 0 || source_total > max_bytes) return false;
    try {
        output.assign(total, 0);
    } catch (...) {
        return false;
    }
    const auto* input = static_cast<const unsigned char*>(source);
    for (GLsizei y = 0; y < new_height; ++y) {
        const int64_t mapped_y = static_cast<int64_t>(std::floor((target_y_offset + y) / scale)) - source_y_offset;
        const GLsizei sy = static_cast<GLsizei>(std::max<int64_t>(0, std::min<int64_t>(height - 1, mapped_y)));
        const unsigned char* src_row = input + static_cast<size_t>(sy) * source_stride;
        unsigned char* dst_row = output.data() + static_cast<size_t>(y) * target_stride;
        for (GLsizei x = 0; x < new_width; ++x) {
            const int64_t mapped_x = static_cast<int64_t>(std::floor((target_x_offset + x) / scale)) - source_x_offset;
            const GLsizei sx = static_cast<GLsizei>(std::max<int64_t>(0, std::min<int64_t>(width - 1, mapped_x)));
            std::memcpy(dst_row + static_cast<size_t>(x) * channels,
                        src_row + static_cast<size_t>(sx) * channels,
                        static_cast<size_t>(channels));
        }
    }
    return true;
}

GLint current_unpack_alignment() {
    using Fn = void (GL_APIENTRY *)(GLenum, GLint*);
    const Fn get_integer = next_function<Fn>("glGetIntegerv");
    GLint alignment = 4;
    if (get_integer) get_integer(GL_UNPACK_ALIGNMENT, &alignment);
    if (alignment != 1 && alignment != 2 && alignment != 4 && alignment != 8) return 4;
    return alignment;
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
    if (scale < 0.999f && width > 0 && height > 0 && width <= 32768 && height <= 32768
            && border == 0 && internalformat == static_cast<GLint>(format)
            && type == GL_UNSIGNED_BYTE && channels != 0 && safe_es2_client_memory()) {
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
            if (resize_pixels(pixels, width, height, channels, current_unpack_alignment(),
                              scale, new_width, new_height, resized, actual_width, actual_height)) {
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
    if (scale < 0.999f && xoffset >= 0 && yoffset >= 0 && width > 0 && height > 0
            && width <= 32768 && height <= 32768 && type == GL_UNSIGNED_BYTE
            && channels != 0 && pixels != nullptr && safe_es2_client_memory()) {
        const GLint new_x = static_cast<GLint>(std::floor(static_cast<double>(xoffset) * scale));
        const GLint new_y = static_cast<GLint>(std::floor(static_cast<double>(yoffset) * scale));
        const GLint end_x = static_cast<GLint>(std::ceil((static_cast<double>(xoffset) + width) * scale));
        const GLint end_y = static_cast<GLint>(std::ceil((static_cast<double>(yoffset) + height) * scale));
        const GLsizei new_width = std::max<GLsizei>(1, end_x - new_x);
        const GLsizei new_height = std::max<GLsizei>(1, end_y - new_y);
        if (new_width < width || new_height < height || new_x != xoffset || new_y != yoffset) {
            std::vector<unsigned char> resized;
            GLsizei actual_width = width;
            GLsizei actual_height = height;
            if (resize_pixels(pixels, width, height, channels, current_unpack_alignment(),
                              scale, new_width, new_height, resized, actual_width, actual_height,
                              xoffset, yoffset, new_x, new_y)) {
                next(target, level, new_x, new_y, actual_width, actual_height,
                     format, type, resized.data());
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

void log_game_texture_capabilities() {
    if (g_compressed_formats_logged.exchange(true)) return;
    using Fn = void (GL_APIENTRY *)(GLenum, GLint*);
    const Fn next = next_function<Fn>("glGetIntegerv");
    if (!next) return;
    GLint max_texture = 0;
    GLint count = 0;
    next(GL_MAX_TEXTURE_SIZE, &max_texture);
    next(0x86A2, &count);
    __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
            "game GL_MAX_TEXTURE_SIZE=%d compressed_format_count=%d", max_texture, count);
    if (count <= 0 || count > 128) return;
    std::vector<GLint> formats;
    try {
        formats.resize(static_cast<size_t>(count));
    } catch (...) {
        __android_log_print(ANDROID_LOG_WARN, "PavoGLES",
                "No memory to inspect compressed texture format list (%d)", count);
        return;
    }
    next(0x86A3, formats.data());
    for (GLint format : formats) {
        __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                "game compressed texture format=0x%x", format);
    }
}

const GLubyte* GL_APIENTRY pavo_glGetString(GLenum name) {
    using Fn = const GLubyte* (GL_APIENTRY *)(GLenum);
    const Fn next = next_function<Fn>("glGetString");
    if (!next) return nullptr;
    const GLubyte* value = next(name);
    if (!value) return value;
    unsigned int bit = 0;
    const char* label = nullptr;
    switch (name) {
        case GL_VENDOR: bit = 1u; label = "GL_VENDOR"; break;
        case GL_RENDERER: bit = 2u; label = "GL_RENDERER"; break;
        case GL_VERSION: bit = 4u; label = "GL_VERSION"; break;
        case GL_SHADING_LANGUAGE_VERSION: bit = 8u; label = "GLSL"; break;
        default: break;
    }
    if (bit != 0) {
        const unsigned int previous = g_context_info_mask.fetch_or(bit);
        if ((previous & bit) == 0) {
            __android_log_print(ANDROID_LOG_INFO, "PavoGLES", "%s: %s",
                    label, reinterpret_cast<const char*>(value));
        }
        if (name == GL_VERSION && (previous & bit) == 0) log_game_texture_capabilities();
    }
    return value;
}

void GL_APIENTRY pavo_glGetIntegerv(GLenum pname, GLint* params) {
    using Fn = void (GL_APIENTRY *)(GLenum, GLint*);
    const Fn next = next_function<Fn>("glGetIntegerv");
    if (!next) return;
    next(pname, params);
    if (pname == 0x86A2 && params && !g_compressed_formats_logged.exchange(true)) {
        const GLint count = params[0];
        __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                "GL_NUM_COMPRESSED_TEXTURE_FORMATS: %d", count);
        if (count > 0 && count <= 128) {
            std::vector<GLint> formats;
            try {
                formats.resize(static_cast<size_t>(count));
            } catch (...) {
                __android_log_print(ANDROID_LOG_WARN, "PavoGLES",
                        "No memory to inspect compressed texture format list (%d)", count);
                return;
            }
            next(0x86A3, formats.data());
            for (GLint format : formats) {
                __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                        "compressed texture format=0x%x", format);
            }
        }
    }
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

void GL_APIENTRY pavo_glCompressedTexSubImage2D(GLenum target, GLint level,
        GLint xoffset, GLint yoffset, GLsizei width, GLsizei height,
        GLenum format, GLsizei imageSize, const void* data) {
    using Fn = void (GL_APIENTRY *)(GLenum, GLint, GLint, GLint, GLsizei, GLsizei,
                                    GLenum, GLsizei, const void*);
    const Fn next = next_function<Fn>("glCompressedTexSubImage2D");
    if (!next) return;
    const unsigned int call = ++g_compressed_sub_calls;
    if (call <= 8) {
        __android_log_print(ANDROID_LOG_INFO, "PavoGLES",
                "glCompressedTexSubImage2D #%u target=0x%x level=%d offset=%d,%d size=%dx%d format=0x%x bytes=%d (passthrough; no recompression)",
                call, target, level, xoffset, yoffset, width, height, format, imageSize);
    }
    next(target, level, xoffset, yoffset, width, height, format, imageSize, data);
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
    if (std::strcmp(name, "glCompressedTexSubImage2D") == 0) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_next[name] = next;
        return reinterpret_cast<EglFuncPointer>(pavo_glCompressedTexSubImage2D);
    }
    if (std::strcmp(name, "glGetString") == 0) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_next[name] = next;
        return reinterpret_cast<EglFuncPointer>(pavo_glGetString);
    }
    if (std::strcmp(name, "glGetIntegerv") == 0) {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_next[name] = next;
        return reinterpret_cast<EglFuncPointer>(pavo_glGetIntegerv);
    }
    return next;
}
}

extern "C" __attribute__((visibility("default"))) EGLAPI void EGLAPIENTRY
AndroidGLESLayer_Initialize(void* layer_id, PfnGetNextLayerProcAddress get_next_layer_proc_address) {
    (void)layer_id;
    (void)get_next_layer_proc_address;
    __android_log_print(ANDROID_LOG_INFO, "PavoGLES", "Pavo GLES texture layer initialized; texture_scale=%.2f", configured_scale());
}

extern "C" __attribute__((visibility("default"))) EGLAPI void* EGLAPIENTRY
AndroidGLESLayer_GetProcAddress(const char* func_name, EglFuncPointer next) {
    return reinterpret_cast<void*>(layer_get_proc_address(func_name, next));
}
