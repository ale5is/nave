package com.pavo.gamebooster;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** Keeps Pavo's local/legacy or wireless ADB session alive across screens and while the FPS overlay is active. */
public final class PavoApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private final Handler main = new Handler(Looper.getMainLooper());
    private int startedActivities;

    private final Runnable disconnectIfUnused = () -> {
        // A new Pavo screen cancels this check in onActivityStarted(). Do not use
        // TRIM_MEMORY_UI_HIDDEN here: it can be reported around window transitions
        // and is not a reliable signal that the user minimized the whole app.
        if (startedActivities != 0) return;
        boolean overlayRunning = getSharedPreferences("pavo_overlay", MODE_PRIVATE)
                .getBoolean("running", false);
        boolean reconnectReturningToApp = getSharedPreferences("pavo_adb_pairing", MODE_PRIVATE)
                .getBoolean("keepalive_until_foreground", false);
        if (!overlayRunning && !reconnectReturningToApp) {
            new Thread(ShizukuCommandClient::disconnect, "PavoAdbAutoDisconnect").start();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        LegacyAdbClient.initialize(this);
        registerActivityLifecycleCallbacks(this);
    }

    @Override public void onActivityStarted(Activity activity) {
        startedActivities++;
        main.removeCallbacks(disconnectIfUnused);
    }

    @Override public void onActivityStopped(Activity activity) {
        startedActivities = Math.max(0, startedActivities - 1);
        if (startedActivities == 0) scheduleDisconnectCheck();
    }

    private void scheduleDisconnectCheck() {
        // Allow Activity transitions to finish before treating zero started
        // activities as leaving/minimizing Pavo.
        main.removeCallbacks(disconnectIfUnused);
        main.postDelayed(disconnectIfUnused, 1800);
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityResumed(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
