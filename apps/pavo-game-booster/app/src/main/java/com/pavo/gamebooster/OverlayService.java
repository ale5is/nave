package com.pavo.gamebooster;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class OverlayService extends Service {
    private static final String CHANNEL = "pavo_monitor";
    private WindowManager wm;
    private TextView view;
    private final Handler main = new Handler();
    private ScheduledExecutorService worker;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(41, notification());
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) { stopSelf(); return; }
        showOverlay();
        startSampling();
    }

    private void startSampling() {
        worker = Executors.newSingleThreadScheduledExecutor();
        worker.execute(FpsReader::start);
        worker.scheduleAtFixedRate(() -> {
            String fps = FpsReader.sample();
            String cpu = DeviceMetrics.cpu();
            String freq = DeviceMetrics.frequency();
            String gpu = DeviceMetrics.gpu();
            String temp = DeviceMetrics.temperature();
            String snapshot = fps + "\n" + cpu + "\n" + freq + "\n" + gpu + "\n" + temp;
            main.post(() -> { if (view != null) view.setText(snapshot); });
        }, 2, 5, TimeUnit.SECONDS);
    }

    private void showOverlay() {
        wm = (WindowManager)getSystemService(Context.WINDOW_SERVICE);
        view = new TextView(this);
        view.setTextColor(0xFFFFFFFF);
        view.setTextSize(12);
        view.setPadding(16, 12, 16, 12);
        view.setBackgroundColor(0xDD142238);
        view.setText("PAVO MONITOR\nMidiendo…");
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.END;
        p.x = 12; p.y = 100;
        try { wm.addView(view, p); } catch (Exception e) { view = null; stopSelf(); }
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

    @Override public int onStartCommand(Intent i, int flags, int id) { return START_STICKY; }

    @Override public void onDestroy() {
        if (worker != null) worker.shutdownNow();
        new Thread(FpsReader::stop, "PavoTimestatsStop").start();
        main.removeCallbacksAndMessages(null);
        if (wm != null && view != null) try { wm.removeView(view); } catch (Exception ignored) {}
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
