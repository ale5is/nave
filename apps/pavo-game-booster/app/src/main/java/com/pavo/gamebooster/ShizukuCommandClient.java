package com.pavo.gamebooster;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.Build;

import rikka.shizuku.Shizuku;

/** Shared ADB-shell command bridge. It never requests permission or starts Root by itself. */
public final class ShizukuCommandClient {
    private static volatile IDisplayCommandService service;
    private static volatile boolean binding;
    private static Shizuku.UserServiceArgs args;

    private static final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            service = IDisplayCommandService.Stub.asInterface(binder);
            binding = false;
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            service = null;
            binding = false;
        }
    };

    private static final Shizuku.OnBinderDeadListener binderDead = () -> {
        service = null;
        binding = false;
    };

    private ShizukuCommandClient() {}

    /** Bind only after an Activity has explicitly obtained Shizuku permission. */
    public static synchronized boolean connect(Context context) {
        // Android 11+ uses Pavo's embedded Wireless ADB client exclusively.
        // Do not silently fall back to a separately installed Shizuku server.
        if (AdbCompat.isSupported()) return AdbCompat.isConnected();
        try {
            if (Build.VERSION.SDK_INT < 24) return LegacyAdbClient.isConnected();
            if (!Shizuku.pingBinder() || Shizuku.getUid() != 2000
                    || Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            if (service != null) return true;
            if (binding) return true;
            if (args == null) {
                args = new Shizuku.UserServiceArgs(
                        new ComponentName(context.getPackageName(), DisplayCommandService.class.getName()))
                        .daemon(false).processNameSuffix("command")
                        .debuggable(false).version(1);
                Shizuku.addBinderDeadListener(binderDead);
            }
            binding = true;
            Shizuku.bindUserService(args, connection);
            return true;
        } catch (Throwable error) {
            binding = false;
            service = null;
            return false;
        }
    }

    public static boolean isConnected() {
        if (AdbCompat.isSupported()) return AdbCompat.isConnected();
        if (LegacyAdbClient.isConnected()) return true;
        return isShizukuConnected();
    }

    public static boolean isShizukuConnected() {
        if (Build.VERSION.SDK_INT < 24 || AdbCompat.isSupported()) return false;
        try {
            return service != null && Shizuku.pingBinder() && Shizuku.getUid() == 2000
                    && Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) { return false; }
    }

    public static String execute(String command, long timeoutMs) {
        // Never route API 30+ commands to Shizuku if Pavo's own ADB session is
        // disconnected or rejects a command. Surface the real unavailable state.
        if (AdbCompat.isSupported()) return AdbCompat.execute(command, timeoutMs);
        // Android 5–10: try Pavo's own legacy loopback ADB before consulting
        // Shizuku. The connect attempt runs at the call site (all feature
        // commands are dispatched from worker threads), never on the UI thread.
        if (LegacyAdbClient.isSupported()) {
            if (!LegacyAdbClient.isConnected()) LegacyAdbClient.connect();
            if (LegacyAdbClient.isConnected()) {
                String localResult = LegacyAdbClient.execute(command, timeoutMs);
                if (localResult != null) return localResult;
            }
        }
        IDisplayCommandService current = service;
        if (current == null || !isConnected()) return null;
        try { return current.execute(command, timeoutMs); }
        catch (RemoteException | RuntimeException error) {
            service = null;
            binding = false;
            return null;
        }
    }

    /** Stops only Pavo's dedicated UserService process; the Shizuku server stays untouched. */
    public static synchronized void disconnect() {
        LegacyAdbClient.disconnect();
        if (AdbCompat.isSupported()) {
            AdbCompat.disconnect();
            return;
        }
        if (Build.VERSION.SDK_INT < 24) return;
        IDisplayCommandService current = service;
        service = null;
        boolean wasBinding = binding;
        binding = false;
        boolean removed = false;
        try {
            if (args != null && (wasBinding || current != null) && Shizuku.pingBinder()) {
                Shizuku.unbindUserService(args, connection, true);
                removed = true;
            }
        } catch (Throwable ignored) {}
        if (!removed && current != null) {
            try { current.destroy(); } catch (Throwable ignored) {}
        }
    }
}
