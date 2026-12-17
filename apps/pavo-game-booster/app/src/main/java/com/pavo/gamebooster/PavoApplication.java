package com.pavo.gamebooster;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** Keeps wireless ADB alive across screen changes and while the FPS overlay is active. */
public final class PavoApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private final Handler main = new Handler(Looper.getMainLooper());
    private int startedActivities;
    // Activity stop/start callbacks can briefly report zero while moving between
    // Pavo screens. Only TRIM_MEMORY_UI_HIDDEN marks the whole app as backgrounded.
    private boolean appUiHidden;
    private final Runnable disconnectIfUnused = () -> {
        if (startedActivities != 0 || !appUiHidden) return;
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
        appUiHidden = false;
        main.removeCallbacks(disconnectIfUnused);
    }

    @Override public void onActivityStopped(Activity activity) {
        startedActivities = Math.max(0, startedActivities - 1);
        if (startedActivities == 0) scheduleDisconnectCheck();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            appUiHidden = true;
            if (startedActivities == 0) scheduleDisconnectCheck();
        }
    }

    private void scheduleDisconnectCheck() {
        // Debounce lifecycle callbacks; a screen transition is not an app exit.
        main.removeCallbacks(disconnectIfUnused);
        main.postDelayed(disconnectIfUnused, 900);
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityResumed(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
