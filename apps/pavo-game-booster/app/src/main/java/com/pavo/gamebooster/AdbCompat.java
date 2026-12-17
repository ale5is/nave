package com.pavo.gamebooster;

import android.content.Context;
import android.os.Build;

/**
 * Keeps the Kadb/Kotlin implementation unloaded on legacy Android releases.
 * The app remains installable on API 21–22 even though the embedded ADB client
 * itself requires API 23+ and is only enabled for Wireless debugging on API 30+.
 */
public final class AdbCompat {
    private AdbCompat() {}

    public static boolean isSupported() { return Build.VERSION.SDK_INT >= 30; }

    public static boolean isConnected() {
        Call call = invoke("isConnected", new Class<?>[0]);
        return call.value instanceof Boolean && (Boolean) call.value;
    }

    public static boolean isPaired(Context context) {
        Call call = invoke("isPaired", new Class<?>[]{Context.class}, context.getApplicationContext());
        return call.value instanceof Boolean && (Boolean) call.value;
    }

    public static boolean hasIdentity(Context context) {
        Call call = invoke("hasIdentity", new Class<?>[]{Context.class}, context.getApplicationContext());
        return call.value instanceof Boolean && (Boolean) call.value;
    }

    public static String pair(Context context, int port, String code) {
        Call call = invoke("pair", new Class<?>[]{Context.class, int.class, String.class},
                context.getApplicationContext(), port, code);
        return call.error != null ? call.error : (call.value == null ? null : String.valueOf(call.value));
    }

    public static String pair(Context context, String host, int port, String code) {
        Call call = invoke("pair", new Class<?>[]{Context.class, String.class, int.class, String.class},
                context.getApplicationContext(), host, port, code);
        return call.error != null ? call.error : (call.value == null ? null : String.valueOf(call.value));
    }

    public static String connect(Context context, int port) {
        Call call = invoke("connect", new Class<?>[]{Context.class, int.class},
                context.getApplicationContext(), port);
        return call.error != null ? call.error : (call.value == null ? null : String.valueOf(call.value));
    }

    public static String connect(Context context, String host, int port) {
        Call call = invoke("connect", new Class<?>[]{Context.class, String.class, int.class},
                context.getApplicationContext(), host, port);
        return call.error != null ? call.error : (call.value == null ? null : String.valueOf(call.value));
    }

    public static String execute(String command, long timeoutMs) {
        Call call = invoke("execute", new Class<?>[]{String.class, long.class}, command, timeoutMs);
        return call.error == null && call.value != null ? String.valueOf(call.value) : null;
    }

    public static void disconnect() { invoke("disconnect", new Class<?>[0]); }

    private static final class Call {
        final Object value;
        final String error;
        Call(Object value, String error) { this.value = value; this.error = error; }
    }

    private static Call invoke(String method, Class<?>[] parameterTypes, Object... args) {
        if (!isSupported()) return new Call(null, "ADB integrado no disponible en esta versión de Android.");
        try {
            Class<?> bridge = Class.forName("com.pavo.gamebooster.PavoAdbBridge");
            return new Call(bridge.getMethod(method, parameterTypes).invoke(null, args), null);
        } catch (Throwable error) {
            Throwable cause = error.getCause() == null ? error : error.getCause();
            String message = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
            return new Call(null, message);
        }
    }
}
