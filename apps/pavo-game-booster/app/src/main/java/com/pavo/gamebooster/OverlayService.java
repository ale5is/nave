package com.pavo.gamebooster;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.pm.ServiceInfo;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.content.Context;
import android.content.Intent;
import android.util.TypedValue;
import java.util.Locale;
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
    private volatile ScreenCaptureFpsMonitor screenCaptureMonitor;
    private volatile String screenCaptureFps = "FPS --";
    private static final String EXTRA_PROJECTION_RESULT = "pavo_projection_result";
    private static final String EXTRA_PROJECTION_DATA = "pavo_projection_data";

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) { stopSelf(); return; }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("running", true).apply();
        showOverlay();
        startSampling();
    }

    private void startSampling() {
        worker = Executors.newSingleThreadScheduledExecutor();
        worker.scheduleAtFixedRate(() -> {
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            StringBuilder snapshot = new StringBuilder();
            if (prefs.getBoolean("show_root_mode", true)) {
                appendLine(snapshot, "MODO", RootShell.isRootMode() ? "ROOT · MAGISK" : "SIN ROOT");
            }
            applyOverlayAppearance(prefs);
            if (prefs.getBoolean("show_fps", true)) {
                if (RootShell.isRootMode()) {
                    FpsReader.start();
                    String fps = FpsReader.sample();
                    appendLine(snapshot, "FPS", fps == null ? "--" : fps.replaceFirst("^FPS\\s*", ""));
                } else {
                    appendLine(snapshot, "FPS", screenCaptureMonitor == null
                            ? "permiso de captura requerido"
                            : screenCaptureFps.replaceFirst("^FPS\\s*", ""));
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
                    ? "Overlay sin métricas\nActiva elementos desde Pavo Game Booster" : snapshot.toString();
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
        if (Math.abs(appliedTextSize - sp) < 0.1f) return;
        appliedTextSize = sp;
        int pad = Math.round(sp * 1.15f);
        main.post(() -> {
            if (view != null) {
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
                view.setPadding(pad, Math.round(pad * 0.85f), pad, Math.round(pad * 0.85f));
            }
        });
    }

    private static void appendLine(StringBuilder target, String label, String value) {
        if (target.length() > 0) target.append('\n');
        String clean = value == null ? "N/D" : value
                .replaceFirst("^(RAM|CPU|GPU|Temp máx\\.|Temp|CPU0):\\s*", "");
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
        view.setText("FPS  Buscando…\nRAM  --\nCPU  --\nGPU  --");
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
        return b.setContentTitle("Pavo Game Booster").setContentText("Monitor de juego activo")
                .setSmallIcon(android.R.drawable.ic_menu_info_details).setOngoing(true).build();
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        int resultCode = i == null ? android.app.Activity.RESULT_CANCELED
                : i.getIntExtra(EXTRA_PROJECTION_RESULT, android.app.Activity.RESULT_CANCELED);
        Intent projectionData = i == null ? null : (Build.VERSION.SDK_INT >= 33
                ? i.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent.class)
                : getLegacyProjectionData(i));
        boolean hasProjection = resultCode == android.app.Activity.RESULT_OK && projectionData != null;
        startForegroundForMode(hasProjection);
        if (hasProjection) startScreenCaptureEngine(resultCode, projectionData);
        return hasProjection ? START_NOT_STICKY : START_STICKY;
    }

    @SuppressWarnings("deprecation")
    private Intent getLegacyProjectionData(Intent intent) {
        return intent.getParcelableExtra(EXTRA_PROJECTION_DATA);
    }

    private void startForegroundForMode(boolean hasProjection) {
        if (Build.VERSION.SDK_INT >= 34) {
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            if (hasProjection) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            startForeground(41, notification(), type);
        } else if (Build.VERSION.SDK_INT >= 29) {
            int type = hasProjection ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0;
            startForeground(41, notification(), type);
        } else {
            startForeground(41, notification());
        }
    }

    private void startScreenCaptureEngine(int resultCode, Intent projectionData) {
        try {
            MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            MediaProjection projection = manager.getMediaProjection(resultCode, projectionData);
            if (projection == null) {
                screenCaptureFps = "FPS no disponible";
                return;
            }
            screenCaptureMonitor = new ScreenCaptureFpsMonitor(this, projection, fps -> {
                screenCaptureFps = String.format(Locale.US, "FPS %.0f", fps);
            }, () -> {
                screenCaptureMonitor = null;
                screenCaptureFps = "FPS captura detenida";
            });
            screenCaptureMonitor.start();
        } catch (Exception e) {
            screenCaptureFps = "FPS captura no disponible";
            android.util.Log.e("PavoOverlay", "No se pudo iniciar la captura de FPS", e);
        }
    }

    @Override public void onDestroy() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("running", false).apply();
        if (worker != null) worker.shutdownNow();
        if (screenCaptureMonitor != null) {
            screenCaptureMonitor.stop();
            screenCaptureMonitor = null;
        }
        new Thread(FpsReader::stop, "PavoTimestatsStop").start();
        main.removeCallbacksAndMessages(null);
        if (wm != null && view != null) try { wm.removeView(view); } catch (Exception ignored) {}
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
