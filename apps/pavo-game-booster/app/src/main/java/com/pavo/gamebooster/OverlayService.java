package com.pavo.gamebooster;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.util.TypedValue;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.TextView;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class OverlayService extends Service {
    private static final String CHANNEL = "pavo_monitor";
    private static final String PREFS = "pavo_overlay";
    private WindowManager wm;
    private TextView view;
    private WindowManager.LayoutParams params;
    private final Handler main = new Handler();
    private ScheduledExecutorService worker;
    private float downRawX, downRawY;
    private int downX, downY;
    private boolean moved;
    private float appliedTextSize = -1f;
    private float appliedResolutionScale = -1f;
    private int appliedScreenWidth = -1, appliedScreenHeight = -1;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) { stopSelf(); return; }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("running", true).apply();
        // Reuse a permission already granted from the main screen. This call
        // never opens Shizuku's permission UI or asks Magisk for Root.
        if (!AdbCompat.isSupported()) ShizukuCommandClient.connect(this);
        showOverlay();
        startSampling();
    }

    private void startSampling() {
        worker = Executors.newSingleThreadScheduledExecutor();
        worker.scheduleAtFixedRate(() -> {
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            StringBuilder snapshot = new StringBuilder();
            if (prefs.getBoolean("show_fps", true) && !RootShell.isRootMode()
                    && LegacyAdbClient.isSupported() && !LegacyAdbClient.isConnected()) {
                // The sampler runs on this worker, never on the service/UI thread.
                LegacyAdbClient.connect();
            }
            if (prefs.getBoolean("show_root_mode", true)) {
                String mode = RootShell.isRootMode() ? LocalizedActivity.translate(this, "ROOT · MAGISK")
                        : AdbCompat.isSupported()
                        ? (AdbCompat.isConnected() ? LocalizedActivity.translate(this, "ADB INTEGRADO · SIN ROOT") : LocalizedActivity.translate(this, "ADB INTEGRADO DESCONECTADO"))
                        : LegacyAdbClient.isConnected() ? LocalizedActivity.translate(this, "ADB LOCAL · SIN ROOT")
                        : ShizukuCommandClient.isConnected() ? LocalizedActivity.translate(this, "SHIZUKU · RESPALDO") : LocalizedActivity.translate(this, "SIN ROOT · ADB DESCONECTADO");
                appendLine(snapshot, "MODO", mode);
            }
            applyOverlayAppearance(prefs);
            if (prefs.getBoolean("show_fps", true)) {
                if (RootShell.isRootMode() || ShizukuCommandClient.isConnected()) {
                    FpsReader.start();
                    String fps = FpsReader.sample();
                    appendLine(snapshot, "FPS", fps == null ? "--" : fps.replaceFirst("^FPS\\s*", ""));
                } else {
                    appendLine(snapshot, "FPS", AdbCompat.isSupported()
                            ? LocalizedActivity.translate(this, "conecta ADB integrado en Pavo · sin Root")
                            : Build.VERSION.SDK_INT >= 24
                                ? LocalizedActivity.translate(this, "ADB local no disponible · conecta Shizuku")
                                : LocalizedActivity.translate(this, "ADB local no disponible · requiere Root"));
                }
            } else {
                FpsReader.stop();
            }
            if (prefs.getBoolean("show_ram", true)) appendLine(snapshot, "RAM", DeviceMetrics.memory(this));
            if (prefs.getBoolean("show_cpu", true)) appendLine(snapshot, "CPU", DeviceMetrics.cpu());
            if (prefs.getBoolean("show_cpu_frequency", false)) appendLine(snapshot, "CPU MHz", DeviceMetrics.frequency());
            if (prefs.getBoolean("show_gpu", true)) appendLine(snapshot, "GPU", DeviceMetrics.gpu());
            if (prefs.getBoolean("show_temperature", false)) appendLine(snapshot, "TEMP", DeviceMetrics.temperature());
            String rendered = snapshot.length() == 0
                    ? LocalizedActivity.translate(this, "Overlay sin métricas\nActiva elementos desde Pavo Game Booster") : snapshot.toString();
            main.post(() -> { if (view != null) view.setText(rendered); });
        }, 1, 1, TimeUnit.SECONDS);
    }

    private void applyOverlayAppearance(SharedPreferences prefs) {
        if (view == null) return;
        String size = prefs.getString("overlay_size", "medium");
        float sp;
        if ("small".equals(size)) sp = 10f;
        else if ("large".equals(size)) sp = 15f;
        else if ("custom".equals(size)) sp = prefs.getFloat("overlay_custom_sp", 12f);
        else sp = 12f;
        DisplayMetrics screen = new DisplayMetrics();
        if (wm == null) return;
        wm.getDefaultDisplay().getMetrics(screen);
        float scale = resolutionScale(screen.widthPixels, screen.heightPixels);
        if (Math.abs(appliedTextSize - sp) < 0.1f
                && Math.abs(appliedResolutionScale - scale) < 0.01f
                && appliedScreenWidth == screen.widthPixels && appliedScreenHeight == screen.heightPixels) return;
        appliedTextSize = sp;
        appliedResolutionScale = scale;
        appliedScreenWidth = screen.widthPixels;
        appliedScreenHeight = screen.heightPixels;
        float scaledSp = sp * scale;
        int pad = Math.max(6, Math.round(sp * 1.15f * scale));
        main.post(() -> {
            if (view != null) {
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, scaledSp);
                view.setPadding(pad, Math.round(pad * 0.85f), pad, Math.round(pad * 0.85f));
                view.setMaxWidth(Math.max(1, Math.round(screen.widthPixels * 0.42f)));
                if (params != null && wm != null) {
                    params.x = Math.min(Math.max(0, params.x), Math.max(0, screen.widthPixels - view.getWidth()));
                    params.y = Math.min(Math.max(0, params.y), Math.max(0, screen.heightPixels - view.getHeight()));
                    try { wm.updateViewLayout(view, params); } catch (Exception ignored) {}
                }
            }
        });
    }

    private static float resolutionScale(int width, int height) {
        float factor = Math.min(width, height) / 1080f;
        return Math.max(0.72f, Math.min(1f, factor));
    }

    private void appendLine(StringBuilder target, String label, String value) {
        if (target.length() > 0) target.append('\n');
        String clean = value == null ? "N/D" : value
                .replaceFirst("^(RAM|CPU|GPU|Temp máx\\.|Temp|CPU0):\\s*", "");
        clean = clean.replace("muestreando", LocalizedActivity.translate(this, "muestreando"))
                .replace("frecuencia N/D", LocalizedActivity.translate(this, "frecuencia N/D"))
                .replace("carga N/D", LocalizedActivity.translate(this, "carga N/D"))
                .replace("kernel sin sensor legible", LocalizedActivity.translate(this, "kernel sin sensor legible"))
                .replace("usados", LocalizedActivity.translate(this, "usados"))
                .replace("Temp máx.", LocalizedActivity.translate(this, "Temp máx."))
                .replace("N/D", LocalizedActivity.translate(this, "N/D"));
        target.append(label).append("  ").append(clean);
    }

    private void showOverlay() {
        wm = (WindowManager)getSystemService(Context.WINDOW_SERVICE);
        view = new TextView(this);
        view.setTextColor(0xFFFFFFFF);
        view.setTextSize(12);
        view.setPadding(16, 14, 16, 14);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6162438);
        bg.setCornerRadius(18f);
        bg.setStroke(1, 0xFF4B78A8);
        view.setBackground(bg);
        view.setText(LocalizedActivity.translate(this, "FPS  Buscando…\nRAM  --\nCPU  --\nGPU  --"));
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        params.x = Math.max(0, p.getInt("x", 16));
        params.y = Math.max(0, p.getInt("y", 120));
        view.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = event.getRawX(); downRawY = event.getRawY();
                    downX = params.x; downY = params.y; moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int dx = (int)(event.getRawX() - downRawX);
                    int dy = (int)(event.getRawY() - downRawY);
                    if (Math.abs(dx) + Math.abs(dy) > 6) moved = true;
                    DisplayMetrics screen = new DisplayMetrics();
                    wm.getDefaultDisplay().getMetrics(screen);
                    int maxX = Math.max(0, screen.widthPixels - view.getWidth());
                    int maxY = Math.max(0, screen.heightPixels - view.getHeight());
                    params.x = Math.min(maxX, Math.max(0, downX + dx));
                    params.y = Math.min(maxY, Math.max(0, downY + dy));
                    try { wm.updateViewLayout(view, params); } catch (Exception ignored) {}
                    return true;
                case MotionEvent.ACTION_UP:
                    if (moved) getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putInt("x", params.x).putInt("y", params.y).apply();
                    return true;
            }
            return true;
        });
        try { wm.addView(view, params); } catch (Exception e) { view = null; stopSelf(); }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "Pavo Game Booster", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
    }

    private Notification notification() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setContentTitle("Pavo Game Booster").setContentText(LocalizedActivity.translate(this, "Monitor de juego activo"))
                .setSmallIcon(android.R.drawable.ic_menu_info_details).setOngoing(true).build();
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForegroundForMode();
        return START_STICKY;
    }

    private void startForegroundForMode() {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(41, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(41, notification());
        }
    }

    @Override public void onDestroy() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("running", false).apply();
        if (worker != null) worker.shutdownNow();
        new Thread(() -> {
            FpsReader.stop();
        }, "PavoOverlayShutdown").start();
        main.removeCallbacksAndMessages(null);
        if (wm != null && view != null) try { wm.removeView(view); } catch (Exception ignored) {}
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
