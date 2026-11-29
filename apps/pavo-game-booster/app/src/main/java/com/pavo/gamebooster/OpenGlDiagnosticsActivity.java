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

public class OpenGlDiagnosticsActivity extends Activity {
    private TextView output;
    private String report = "Diagnóstico pendiente.";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText("DIAGNÓSTICO OPENGL ES");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(22);
        root.addView(title);

        TextView explanation = new TextView(this);
        explanation.setText("Consulta el controlador gráfico real, la versión GLES, los límites y los formatos de textura que anuncia. Esta pantalla no modifica el juego ni fuerza formatos incompatibles.");
        explanation.setTextColor(0xFFEAF2FF);
        explanation.setPadding(0, 12, 0, 12);
        root.addView(explanation);

        Button refresh = new Button(this);
        refresh.setText("ANALIZAR CONTROLADOR");
        refresh.setOnClickListener(v -> runDiagnostics());
        root.addView(refresh);

        Button copy = new Button(this);
        copy.setText("COPIAR INFORME");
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
        output.setText("Preparado. Pulsa ANALIZAR CONTROLADOR.");
        root.addView(output);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void runDiagnostics() {
        output.setText("Creando contexto EGL temporal y consultando el controlador…");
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
                    EGL10.EGL_RENDERABLE_TYPE, 4,
                    EGL10.EGL_RED_SIZE, 8,
                    EGL10.EGL_GREEN_SIZE, 8,
                    EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] configCount = new int[1];
            if (!egl.eglChooseConfig(display, configAttributes, configs, 1, configCount) || configCount[0] == 0) {
                throw new IllegalStateException("No se encontró una configuración EGL para GLES2.");
            }

            int[] surfaceAttributes = {EGL10.EGL_WIDTH, 1, EGL10.EGL_HEIGHT, 1, EGL10.EGL_NONE};
            surface = egl.eglCreatePbufferSurface(display, configs[0], surfaceAttributes);
            if (surface == EGL10.EGL_NO_SURFACE) throw new IllegalStateException("No se pudo crear EGL pbuffer: 0x" + Integer.toHexString(egl.eglGetError()));

            int[] contextAttributes = {0x3098, 2, EGL10.EGL_NONE};
            context = egl.eglCreateContext(display, configs[0], EGL10.EGL_NO_CONTEXT, contextAttributes);
            if (context == EGL10.EGL_NO_CONTEXT) throw new IllegalStateException("No se pudo crear contexto GLES2: 0x" + Integer.toHexString(egl.eglGetError()));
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
            out.append("EGL_CLIENT_APIS: ").append(safeString(egl.eglQueryString(display, EGL10.EGL_CLIENT_APIS))).append("\n");
            out.append("EGL_EXTENSIONS: ").append(safeString(egl.eglQueryString(display, EGL10.EGL_EXTENSIONS))).append("\n");
            out.append("EGL_INITIALIZED_VERSION: ").append(version[0]).append('.').append(version[1]).append("\n");
            out.append("GL_VENDOR: ").append(vendor).append("\n");
            out.append("GL_RENDERER: ").append(renderer).append("\n");
            out.append("GL_VERSION: ").append(versionString).append("\n");
            out.append("GLSL: ").append(shading).append("\n");
            out.append("CAPA GLES DEL SISTEMA: ").append(Build.VERSION.SDK_INT >= 29
                    ? "disponible desde Android 10; la carga externa requiere Root o app objetivo depurable"
                    : "no disponible: Android anterior a 10").append("\n\n");

            out.append("LÍMITES DEL CONTROLADOR\n");
            out.append("GL_MAX_TEXTURE_SIZE: ").append(query(GLES20.GL_MAX_TEXTURE_SIZE)).append("\n");
            out.append("GL_MAX_CUBE_MAP_TEXTURE_SIZE: ").append(query(0x851C)).append("\n");
            out.append("GL_MAX_TEXTURE_IMAGE_UNITS: ").append(query(0x8872)).append("\n");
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
            out.append("ETC2: ").append(versionString.contains("OpenGL ES 3.") || versionString.contains("OpenGL ES 3 ")
                    ? "incluido en GLES 3.x" : "no se puede confirmar con este contexto GLES2").append("\\n");
            appendExtension(out, extensions, "GL_EXT_texture_compression_s3tc", "S3TC / DXT");
            appendExtension(out, extensions, "GL_EXT_texture_compression_dxt1", "DXT1");
            appendExtension(out, extensions, "GL_IMG_texture_compression_pvrtc", "PowerVR PVRTC");
            appendExtension(out, extensions, "GL_AMD_compressed_ATC_texture", "AMD ATC");
            appendExtension(out, extensions, "GL_KHR_texture_compression_astc_ldr", "ASTC LDR");
            appendExtension(out, extensions, "GL_OES_texture_float", "Texturas float");
            appendExtension(out, extensions, "GL_OES_depth_texture", "Texturas depth");
            appendExtension(out, extensions, "GL_OES_packed_depth_stencil", "Depth/stencil empaquetado");

            out.append("\nINTERPRETACIÓN\n");
            out.append("Estos datos describen capacidades anunciadas por el controlador, no garantizan que un juego las utilice. No se fuerza ninguna extensión ni se interceptan llamadas del juego.\n");
            out.append("La reducción real de texturas, la recompresión, los cambios de shaders y la emulación de GPU requieren una capa GLES compatible y pruebas por juego.\n");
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

    private static String safeString(String value) {
        return value == null ? "No disponible" : value;
    }

    private static String formatName(int format) {
        switch (format) {
            case 0x8D64: return "ETC1 RGB8";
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

    private static void appendExtension(StringBuilder out, String extensions, String name, String label) {
        boolean supported = (" " + extensions + " ").contains(" " + name + " ");
        out.append(label).append(": ").append(supported ? "SÍ" : "no anunciado").append("\n");
    }
}
