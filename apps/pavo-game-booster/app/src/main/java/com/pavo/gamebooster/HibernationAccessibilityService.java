package com.pavo.gamebooster;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Arrays;
import java.util.List;

public class HibernationAccessibilityService extends AccessibilityService {
    private static final String PREFS = "hibernation_queue";
    private final android.os.Handler handler = new android.os.Handler();
    private boolean actionPending = false;
    private int attempts = 0;

    public static boolean isEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        String expected = new ComponentName(context, HibernationAccessibilityService.class)
                .flattenToString();
        for (String item : enabled.split(":")) {
            if (expected.equalsIgnoreCase(item)) return true;
        }
        return false;
    }

    public static void startBatch(Context context, List<String> packages) {
        StringBuilder queue = new StringBuilder();
        for (String name : packages) {
            if (name == null || name.equals(context.getPackageName()) ||
                    !name.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")) continue;
            if (queue.length() > 0) queue.append("\n");
            queue.append(name);
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString("queue", queue.toString()).putInt("index", 0)
                .putBoolean("active", queue.length() > 0).putInt("closed", 0)
                .putInt("skipped", 0).putInt("phase", 0).apply();
        if (queue.length() > 0) openCurrent(context);
    }

    private static void openCurrent(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String[] queue = prefs.getString("queue", "").split("\n");
        int index = prefs.getInt("index", 0);
        if (!prefs.getBoolean("active", false)) return;
        if (index >= queue.length || queue[index].isEmpty()) {
            prefs.edit().putBoolean("active", false).putInt("phase", 0).apply();
            Intent backToPavo = new Intent(context, MainActivity.class);
            backToPavo.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(backToPavo);
            return;
        }
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + queue[index]));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override public void onServiceConnected() {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED |
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS |
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            info.notificationTimeout = 100;
            setServiceInfo(info);
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        String source = event.getPackageName().toString().toLowerCase();
        if (!source.contains("settings")) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean("active", false) || actionPending) return;
        int phase = prefs.getInt("phase", 0);
        actionPending = true;
        handler.postDelayed(() -> {
            actionPending = false;
            if (phase == 0) clickForceStop();
            else if (phase == 1) clickConfirm();
        }, 350);
    }

    private void clickForceStop() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean("active", false) || prefs.getInt("phase", 0) != 0) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo button = findClickable(root, Arrays.asList(
                "forzar detención", "forzar detencion", "force stop"));
        if (button != null && button.isEnabled()) {
            prefs.edit().putInt("phase", 1).apply();
            button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            attempts = 0;
            handler.postDelayed(this::clickConfirm, 500);
            return;
        }
        if (++attempts >= 5) {
            skipCurrent();
        } else {
            handler.postDelayed(this::clickForceStop, 500);
        }
    }

    private void clickConfirm() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean("active", false) || prefs.getInt("phase", 0) != 1) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo button = findClickable(root, Arrays.asList(
                "aceptar", "accept", "ok", "force stop", "forzar detención",
                "forzar detencion"));
        if (button != null && button.isEnabled()) {
            prefs.edit().putInt("phase", 2).putInt("closed", prefs.getInt("closed", 0) + 1).apply();
            button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            handler.postDelayed(this::next, 900);
        } else if (++attempts >= 5) {
            skipCurrent();
        } else {
            handler.postDelayed(this::clickConfirm, 500);
        }
    }

    private AccessibilityNodeInfo findClickable(AccessibilityNodeInfo root, List<String> labels) {
        if (root == null) return null;
        for (String label : labels) {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(label);
            if (nodes == null) continue;
            for (AccessibilityNodeInfo node : nodes) {
                AccessibilityNodeInfo current = node;
                for (int depth = 0; current != null && depth < 6; depth++) {
                    if (current.isClickable()) return current;
                    current = current.getParent();
                }
            }
        }
        return null;
    }

    private void skipCurrent() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        prefs.edit().putInt("skipped", prefs.getInt("skipped", 0) + 1).apply();
        next();
    }

    private void next() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        int index = prefs.getInt("index", 0) + 1;
        prefs.edit().putInt("index", index).putInt("phase", 0).apply();
        attempts = 0;
        openCurrent(this);
    }

    @Override public void onInterrupt() {
        handler.removeCallbacksAndMessages(null);
        actionPending = false;
    }
}
