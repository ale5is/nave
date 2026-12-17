package com.pavo.gamebooster;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.opengl.GLES20;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;

public class OpenGlDiagnosticsActivity extends LocalizedActivity {
    private TextView output;
    private String report = "Diagnóstico pendiente.";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText(tr("DIAGNÓSTICO OPENGL ES"));
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(22);
        root.addView(title);

        TextView explanation = new TextView(this);
        explanation.setText(tr("Consulta el controlador gráfico real, la versión GLES, los límites y los formatos de textura que anuncia. Esta pantalla no modifica el juego ni fuerza formatos incompatibles."));
        explanation.setTextColor(0xFFEAF2FF);
        explanation.setPadding(0, 12, 0, 12);
        root.addView(explanation);

        Button refresh = new Button(this);
        refresh.setText(tr("ANALIZAR CONTROLADOR"));
        refresh.setOnClickListener(v -> runDiagnostics());
        root.addView(refresh);

        Button copy = new Button(this);
        copy.setText(tr("COPIAR INFORME"));
        copy.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Pavo OpenGL ES", report));
                output.setText(report + "\n\nInforme copiado al portapapeles.");
            }
        });
        root.addView(copy);

        output = new TextView(this);
        output.setTextColor(0xFFEAF2FF);
        output.setTextSize(14);
        output.setTextIsSelectable(true);
        output.setPadding(0, 16, 0, 16);
        output.setText(tr("Preparado. Pulsa ANALIZAR CONTROLADOR."));
        root.addView(output);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void runDiagnostics() {
        output.setText(tr("Creando contexto EGL temporal y consultando el controlador…"));
        new Thread(() -> {
            String result = inspectGles();
            report = result;
            runOnUiThread(() -> output.setText(result));
        }, "PavoGlesProbe").start();
    }

    private String inspectGles() {
        EGL10 egl = null;
        EGLDisplay display = null;
        EGLSurface surface = null;
        EGLContext context = null;
        boolean initialized = false;
        int requestedGlesVersion = 2;
        StringBuilder out = new StringBuilder();
        out.append("PAVO GAME BOOSTER · OPENGL ES\n");
        out.append("Android API: ").append(Build.VERSION.SDK_INT).append("\n");
        out.append("ABI: ").append(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : Build.CPU_ABI).append("\n\n");

        try {
            egl = (EGL10) EGLContext.getEGL();
            display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
            if (display == EGL10.EGL_NO_DISPLAY) throw new IllegalStateException("eglGetDisplay falló: 0x" + Integer.toHexString(egl.eglGetError()));

            int[] version = new int[2];
            if (!egl.eglInitialize(display, version)) throw new IllegalStateException("eglInitialize falló: 0x" + Integer.toHexString(egl.eglGetError()));
            initialized = true;

            int[] configAttributes = {
                    EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT,
                    EGL10.EGL_RENDERABLE_TYPE, 0x0040,
                    EGL10.EGL_RED_SIZE, 8,
                    EGL10.EGL_GREEN_SIZE, 8,
                    EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] configCount = new int[1];
            boolean es3Config = egl.eglChooseConfig(display, configAttributes, configs, 1, configCount)
                    && configCount[0] > 0;
            if (!es3Config) {
                egl.eglGetError();
                configAttributes[3] = 4; // EGL_OPENGL_ES2_BIT
                if (!egl.eglChooseConfig(display, configAttributes, configs, 1, configCount)
                        || configCount[0] == 0) {
                    throw new IllegalStateException("No se encontró una configuración EGL para GLES2.");
                }
            }

            int[] surfaceAttributes = {EGL10.EGL_WIDTH, 1, EGL10.EGL_HEIGHT, 1, EGL10.EGL_NONE};
            surface = egl.eglCreatePbufferSurface(display, configs[0], surfaceAttributes);
            if (surface == EGL10.EGL_NO_SURFACE) throw new IllegalStateException("No se pudo crear EGL pbuffer: 0x" + Integer.toHexString(egl.eglGetError()));

            int[] contextAttributes = {0x3098, es3Config ? 3 : 2, EGL10.EGL_NONE};
            context = egl.eglCreateContext(display, configs[0], EGL10.EGL_NO_CONTEXT, contextAttributes);
            if (context == EGL10.EGL_NO_CONTEXT && es3Config) {
                // GLES3 is optional. Retry with the GLES2 context required by Android.
                egl.eglGetError();
                requestedGlesVersion = 2;
                contextAttributes[1] = 2;
                configAttributes[3] = 4;
                if (!egl.eglChooseConfig(display, configAttributes, configs, 1, configCount)
                        || configCount[0] == 0) {
                    throw new IllegalStateException("No se encontró una configuración EGL para GLES2.");
                }
                egl.eglDestroySurface(display, surface);
                surface = egl.eglCreatePbufferSurface(display, configs[0], surfaceAttributes);
                if (surface == EGL10.EGL_NO_SURFACE) {
                    throw new IllegalStateException("No se pudo crear EGL pbuffer GLES2: 0x" + Integer.toHexString(egl.eglGetError()));
                }
                context = egl.eglCreateContext(display, configs[0], EGL10.EGL_NO_CONTEXT, contextAttributes);
            } else if (context != EGL10.EGL_NO_CONTEXT) {
                requestedGlesVersion = es3Config ? 3 : 2;
            }
            if (context == EGL10.EGL_NO_CONTEXT) throw new IllegalStateException("No se pudo crear contexto GLES2/GLES3: 0x" + Integer.toHexString(egl.eglGetError()));
            if (!egl.eglMakeCurrent(display, surface, surface, context)) {
                throw new IllegalStateException("eglMakeCurrent falló: 0x" + Integer.toHexString(egl.eglGetError()));
            }

            String vendor = safeString(GLES20.glGetString(GLES20.GL_VENDOR));
            String renderer = safeString(GLES20.glGetString(GLES20.GL_RENDERER));
            String versionString = safeString(GLES20.glGetString(GLES20.GL_VERSION));
            String shading = safeString(GLES20.glGetString(GLES20.GL_SHADING_LANGUAGE_VERSION));
            String extensions = safeString(GLES20.glGetString(GLES20.GL_EXTENSIONS));
            String[] ext = extensions.split("\\s+");

            out.append("EGL_VERSION: ").append(safeString(egl.eglQueryString(display, EGL10.EGL_VERSION))).append("\n");
            out.append("EGL_VENDOR: ").append(safeString(egl.eglQueryString(display, EGL10.EGL_VENDOR))).append("\n");
            out.append("EGL_CLIENT_APIS: ").append(safeString(egl.eglQueryString(display, 0x308D))).append("\n");
            out.append("EGL_EXTENSIONS: ").append(safeString(egl.eglQueryString(display, EGL10.EGL_EXTENSIONS))).append("\n");
            out.append("EGL_INITIALIZED_VERSION: ").append(version[0]).append('.').append(version[1]).append("\n");
            out.append("CONTEXTO GLES SOLICITADO: ").append(requestedGlesVersion).append("\n");
            out.append("GL_VENDOR: ").append(vendor).append("\n");
            out.append("GL_RENDERER: ").append(renderer).append("\n");
            out.append("GL_VERSION: ").append(versionString).append("\n");
            out.append("GLSL: ").append(shading).append("\n");
            out.append("CAPA GLES DEL SISTEMA: ").append(Build.VERSION.SDK_INT >= 29
                    ? "disponible desde Android 10; la carga externa exige app depurable, opt-in de manifiesto API 30+ o sistema userdebug"
                    : "no disponible: Android anterior a 10").append("\n\n");

            out.append("LÍMITES DEL CONTROLADOR\n");
            out.append("GL_MAX_TEXTURE_SIZE: ").append(query(GLES20.GL_MAX_TEXTURE_SIZE)).append("\n");
            out.append("GL_MAX_CUBE_MAP_TEXTURE_SIZE: ").append(query(0x851C)).append("\n");
            out.append("GL_MAX_TEXTURE_IMAGE_UNITS: ").append(query(0x8872)).append("\n");
            out.append("GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS: ").append(query(0x8B4C)).append("\n");
            out.append("GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS: ").append(query(0x8B4D)).append("\n");
            out.append("GL_MAX_RENDERBUFFER_SIZE: ").append(query(0x84E8)).append("\n");
            int[] viewport = new int[2];
            GLES20.glGetIntegerv(0x0D3A, viewport, 0);
            out.append("GL_MAX_VIEWPORT_DIMS: ").append(viewport[0]).append(" x ").append(viewport[1]).append("\n");
            out.append("GL_MAX_VERTEX_ATTRIBS: ").append(query(0x8869)).append("\n");
            out.append("GL_MAX_VARYING_VECTORS: ").append(query(0x8DFC)).append("\n");
            out.append("GL_MAX_FRAGMENT_UNIFORM_VECTORS: ").append(query(0x8DFD)).append("\n\n");

            int compressedCount = query(0x86A2);
            out.append("FORMATOS COMPRIMIDOS ANUNCIADOS: ").append(compressedCount).append("\n");
            if (compressedCount > 0 && compressedCount < 512) {
                int[] formats = new int[compressedCount];
                GLES20.glGetIntegerv(0x86A3, formats, 0);
                for (int format : formats) {
                    out.append("  ").append(formatName(format)).append(" (0x")
                            .append(Integer.toHexString(format).toUpperCase(Locale.US)).append(")\n");
                }
            } else {
                out.append("  El controlador no anuncia una lista consultable de formatos comprimidos.\n");
            }

            out.append("\nEXTENSIONES DE TEXTURAS\n");
            appendExtension(out, extensions, "GL_OES_compressed_ETC1_RGB8_texture", "ETC1");
            boolean gles3 = versionString.contains("OpenGL ES 3.") || versionString.contains("OpenGL ES 3 ");
            boolean etc2Extension = extensions.contains("GL_OES_compressed_ETC2_RGB8_texture")
                    || extensions.contains("GL_OES_compressed_ETC2_RGBA8_texture");
            out.append("ETC2: ").append(gles3 ? "incluido en GLES 3.x"
                    : (etc2Extension ? "anunciado mediante extensión GLES2" : "no anunciado en el contexto GLES2")).append("\n");
            appendExtension(out, extensions, "GL_OES_compressed_ETC2_RGB8_texture", "ETC2 RGB8");
            appendExtension(out, extensions, "GL_OES_compressed_ETC2_RGBA8_texture", "ETC2 RGBA8");
            appendExtension(out, extensions, "GL_OES_compressed_ETC2_punchthroughA_RGBA8_texture", "ETC2 punch-through alpha");
            appendExtension(out, extensions, "GL_EXT_texture_compression_s3tc", "S3TC / DXT");
            appendExtension(out, extensions, "GL_EXT_texture_compression_dxt1", "DXT1");
            appendExtension(out, extensions, "GL_IMG_texture_compression_pvrtc", "PowerVR PVRTC");
            appendExtension(out, extensions, "GL_AMD_compressed_ATC_texture", "AMD ATC");
            appendExtension(out, extensions, "GL_KHR_texture_compression_astc_ldr", "ASTC LDR");
            appendExtension(out, extensions, "GL_KHR_texture_compression_astc_hdr", "ASTC HDR");
            appendExtension(out, extensions, "GL_EXT_texture_compression_rgtc", "RGTC");
            appendExtension(out, extensions, "GL_EXT_texture_compression_bptc", "BPTC");
            boolean anisotropy = (" " + extensions + " ").contains(" GL_EXT_texture_filter_anisotropic ");
            appendExtension(out, extensions, "GL_EXT_texture_filter_anisotropic", "Filtrado anisotrópico");
            if (anisotropy) out.append("  GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT: ").append(query(0x84FF)).append("\n");
            appendExtension(out, extensions, "GL_OES_mapbuffer", "MapBuffer");
            appendExtension(out, extensions, "GL_EXT_map_buffer_range", "MapBufferRange");
            appendExtension(out, extensions, "GL_EXT_sRGB", "Texturas sRGB");
            appendExtension(out, extensions, "GL_EXT_sRGB_write_control", "Control de escritura sRGB");
            appendExtension(out, extensions, "GL_EXT_texture_sRGB_decode", "Control de decodificación sRGB");
            appendExtension(out, extensions, "GL_EXT_multisampled_render_to_texture", "MSAA render-to-texture");
            if (( " " + extensions + " ").contains(" GL_EXT_multisampled_render_to_texture ")) {
                out.append("  GL_MAX_SAMPLES_EXT: ").append(query(0x8D57)).append("\n");
            }
            appendExtension(out, extensions, "GL_APPLE_framebuffer_multisample", "Framebuffer multisample Apple");
            appendExtension(out, extensions, "GL_NV_framebuffer_multisample", "Framebuffer multisample NVIDIA");
            appendExtension(out, extensions, "GL_OES_vertex_array_object", "Vertex Array Objects");
            appendExtension(out, extensions, "GL_OES_element_index_uint", "Índices de 32 bits");
            appendExtension(out, extensions, "GL_EXT_texture_format_BGRA8888", "Texturas BGRA8888");
            appendExtension(out, extensions, "GL_OES_EGL_image_external", "Texturas EGL externas");
            appendExtension(out, extensions, "GL_EXT_discard_framebuffer", "Descartar framebuffer");
            appendExtension(out, extensions, "GL_OES_texture_npot", "Texturas no potencia de dos");
            appendExtension(out, extensions, "GL_OES_texture_float", "Texturas float");
            appendExtension(out, extensions, "GL_OES_texture_half_float", "Texturas half-float");
            appendExtension(out, extensions, "GL_EXT_color_buffer_half_float", "Render target half-float");
            appendExtension(out, extensions, "GL_EXT_color_buffer_float", "Render target float");
            appendExtension(out, extensions, "GL_OES_depth_texture", "Texturas depth");
            appendExtension(out, extensions, "GL_OES_packed_depth_stencil", "Depth/stencil empaquetado");

            boolean mapBuffer = hasExtension(extensions, "GL_OES_mapbuffer")
                    || hasExtension(extensions, "GL_EXT_map_buffer_range");
            boolean halfFloat = hasExtension(extensions, "GL_OES_texture_half_float");
            boolean halfFloatRender = hasExtension(extensions, "GL_EXT_color_buffer_half_float")
                    || hasExtension(extensions, "GL_EXT_color_buffer_float");
            boolean srgbDecode = hasExtension(extensions, "GL_EXT_texture_sRGB_decode");
            boolean msaaRender = hasExtension(extensions, "GL_EXT_multisampled_render_to_texture")
                    || hasExtension(extensions, "GL_APPLE_framebuffer_multisample")
                    || hasExtension(extensions, "GL_NV_framebuffer_multisample");
            out.append("\nOPCIONES TIPO GLTOOLS · COMPATIBILIDAD (SOLO LECTURA)\n");
            out.append("MapBuffer: ").append(mapBuffer ? "extensión nativa anunciada" : "no anunciado; no se emula").append("\n");
            out.append("Half-float: ").append(halfFloat ? "texturas admitidas" : "no anunciado")
                    .append(halfFloatRender ? " · render target también anunciado" : " · render target no confirmado").append("\n");
            out.append("Decodificación sRGB configurable: ").append(srgbDecode ? "anunciada" : "no anunciada").append("\n");
            out.append("MSAA framebuffer: ").append(msaaRender ? "extensión anunciada" : "no anunciado; no se fuerza").append("\n");
            out.append("Anisotropía: ").append(anisotropy ? "admitida" : "no anunciada").append("\n");

            out.append("\nPERFIL DE COMPATIBILIDAD DEL CONTROLADOR\n");
            out.append(gpuProfile(vendor, renderer, versionString)).append("\n");
            out.append("El proceso de diagnóstico creó un contexto GLES2 independiente; no demuestra qué API utiliza un juego concreto ni qué formatos carga en ejecución.\n");
            out.append("\nINTERPRETACIÓN\n");
            out.append("Estos datos describen capacidades anunciadas por el controlador, no garantizan que un juego las utilice. No se fuerza ninguna extensión ni se interceptan llamadas del juego.\n");
            out.append("ETC1/ETC2, S3TC/DXT, PVRTC, ATC y ASTC son formatos diferentes; no se deben intercambiar sin decodificar y volver a codificar con el formato exacto.\n");
            out.append("La recompresión y el cambio de shaders no se activan automáticamente: requieren códecs, validación de calidad y compatibilidad por GPU/juego.\n");
            out.append("GLTools no soporta Vulkan; este diagnóstico consulta GLES2 mediante un contexto EGL temporal.\n");

        } catch (Throwable error) {
            out.append("\nERROR DE DIAGNÓSTICO\n");
            out.append(error.getClass().getSimpleName()).append(": ").append(String.valueOf(error.getMessage())).append("\n");
            out.append("El dispositivo puede no permitir crear un contexto EGL pbuffer GLES2 desde esta app.\n");
        } finally {
            if (egl != null && display != null && display != EGL10.EGL_NO_DISPLAY) {
                try { egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT); } catch (Throwable ignored) {}
                if (context != null && context != EGL10.EGL_NO_CONTEXT) {
                    try { egl.eglDestroyContext(display, context); } catch (Throwable ignored) {}
                }
                if (surface != null && surface != EGL10.EGL_NO_SURFACE) {
                    try { egl.eglDestroySurface(display, surface); } catch (Throwable ignored) {}
                }
                if (initialized) {
                    try { egl.eglTerminate(display); } catch (Throwable ignored) {}
                }
            }
        }
        return out.toString();
    }

    private static String gpuProfile(String vendor, String renderer, String version) {
        String v = (vendor + " " + renderer).toLowerCase(Locale.US);
        StringBuilder result = new StringBuilder();
        if (v.contains("mali")) {
            result.append("Familia ARM Mali detectada. Comprobar extensiones ETC/ASTC anunciadas por este controlador concreto; no asumir soporte por el nombre Mali.");
        } else if (v.contains("adreno") || v.contains("qualcomm")) {
            result.append("Familia Qualcomm Adreno detectada. Comprobar S3TC/ASTC/ETC según la lista real de extensiones; no habilitar formatos ausentes.");
        } else if (v.contains("powervr") || v.contains("imagination")) {
            result.append("Familia PowerVR detectada. Verificar PVRTC y extensiones adicionales en la lista real; no convertir formatos a ciegas.");
        } else if (v.contains("swiftshader")) {
            result.append("SwiftShader detectado: renderizador por software; la carga gráfica puede estar limitada por CPU.");
        } else if (v.contains("intel")) {
            result.append("Controlador Intel detectado. Las capacidades dependen del controlador EGL/GLES activo y no solo del hardware.");
        } else {
            result.append("Familia de GPU no clasificada automáticamente. Usar exclusivamente las extensiones y formatos enumerados arriba.");
        }
        result.append("\nAPI consultada: ").append(version);
        return result.toString();
    }

    private static String safeString(String value) {
        return value == null ? "No disponible" : value;
    }

    private static String formatName(int format) {
        switch (format) {
            case 0x8D64: return "ETC1 RGB8";
            case 0x9270: return "EAC R11";
            case 0x9271: return "EAC signed R11";
            case 0x9272: return "EAC RG11";
            case 0x9273: return "EAC signed RG11";
            case 0x9274: return "ETC2 RGB8";
            case 0x9275: return "ETC2 sRGB8";
            case 0x9276: return "ETC2 RGB8 punch-through alpha";
            case 0x9277: return "ETC2 sRGB8 punch-through alpha";
            case 0x9278: return "ETC2 RGBA8 EAC";
            case 0x9279: return "ETC2 sRGBA8 EAC";
            case 0x93B0: return "ASTC RGBA 4x4";
            case 0x93B1: return "ASTC RGBA 5x4";
            case 0x93B2: return "ASTC RGBA 5x5";
            case 0x93B3: return "ASTC RGBA 6x5";
            case 0x93B4: return "ASTC RGBA 6x6";
            case 0x93B5: return "ASTC RGBA 8x5";
            case 0x93B6: return "ASTC RGBA 8x6";
            case 0x93B7: return "ASTC RGBA 8x8";
            case 0x93B8: return "ASTC RGBA 10x5";
            case 0x93B9: return "ASTC RGBA 10x6";
            case 0x93BA: return "ASTC RGBA 10x8";
            case 0x93BB: return "ASTC RGBA 10x10";
            case 0x93BC: return "ASTC RGBA 12x10";
            case 0x93BD: return "ASTC RGBA 12x12";
            case 0x93D0: return "ASTC sRGBA 4x4";
            case 0x93D1: return "ASTC sRGBA 5x4";
            case 0x93D2: return "ASTC sRGBA 5x5";
            case 0x93D3: return "ASTC sRGBA 6x5";
            case 0x93D4: return "ASTC sRGBA 6x6";
            case 0x93D5: return "ASTC sRGBA 8x5";
            case 0x93D6: return "ASTC sRGBA 8x6";
            case 0x93D7: return "ASTC sRGBA 8x8";
            case 0x93D8: return "ASTC sRGBA 10x5";
            case 0x93D9: return "ASTC sRGBA 10x6";
            case 0x93DA: return "ASTC sRGBA 10x8";
            case 0x93DB: return "ASTC sRGBA 10x10";
            case 0x93DC: return "ASTC sRGBA 12x10";
            case 0x93DD: return "ASTC sRGBA 12x12";
            case 0x83F0: return "S3TC DXT1 RGB";
            case 0x83F1: return "S3TC DXT1 RGBA";
            case 0x83F2: return "S3TC DXT3";
            case 0x83F3: return "S3TC DXT5";
            case 0x8C00: return "PVRTC RGB 4bpp";
            case 0x8C01: return "PVRTC RGB 2bpp";
            case 0x8C02: return "PVRTC RGBA 4bpp";
            case 0x8C03: return "PVRTC RGBA 2bpp";
            case 0x8C92: return "ATC RGB";
            case 0x8C93: return "ATC RGBA explicit alpha";
            case 0x87EE: return "ATC RGBA interpolated alpha";
            default: return "Formato comprimido no catalogado";
        }
    }

    private static int query(int name) {
        int[] value = new int[1];
        GLES20.glGetIntegerv(name, value, 0);
        return value[0];
    }

    private static boolean hasExtension(String extensions, String name) {
        return (" " + extensions + " ").contains(" " + name + " ");
    }

    private static void appendExtension(StringBuilder out, String extensions, String name, String label) {
        boolean supported = (" " + extensions + " ").contains(" " + name + " ");
        out.append(label).append(": ").append(supported ? "SÍ" : "no anunciado").append("\n");
    }
}
