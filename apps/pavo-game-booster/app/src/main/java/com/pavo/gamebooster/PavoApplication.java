package com.pavo.gamebooster;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** Keeps wireless ADB alive while Pavo is in use or its FPS overlay is active. */
public final class PavoApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private final Handler main = new Handler(Looper.getMainLooper());
    private int startedActivities;
    private final Runnable disconnectIfUnused = () -> {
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
        registerActivityLifecycleCallbacks(this);
    }

    @Override public void onActivityStarted(Activity activity) {
        startedActivities++;
        main.removeCallbacks(disconnectIfUnused);
    }

    @Override public void onActivityStopped(Activity activity) {
        startedActivities = Math.max(0, startedActivities - 1);
        if (startedActivities == 0) {
            // Wait for Activity transitions and the overlay toggle's preference
            // update before deciding whether the app has actually been left.
            main.removeCallbacks(disconnectIfUnused);
            main.postDelayed(disconnectIfUnused, 900);
        }
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityResumed(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
