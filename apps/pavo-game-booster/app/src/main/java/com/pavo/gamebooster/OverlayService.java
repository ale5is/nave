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

public class OverlayService extends Service {
    private static final String CHANNEL = "pavo_monitor";
    private WindowManager wm;
    private TextView view;
    private final Handler handler = new Handler();
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (view != null) view.setText(DeviceMetrics.cpu() + "\n"
                    + DeviceMetrics.frequency() + "\n" + DeviceMetrics.temperature());
            handler.postDelayed(this, 1200);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(41, notification());
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) { stopSelf(); return; }
        showOverlay();
        handler.post(tick);
    }

    private void showOverlay() {
        wm = (WindowManager)getSystemService(Context.WINDOW_SERVICE);
        view = new TextView(this);
        view.setTextColor(0xFFFFFFFF);
        view.setTextSize(12);
        view.setPadding(16, 12, 16, 12);
        view.setBackgroundColor(0xDD142238);
        view.setText("PAVO MONITOR");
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
        return b.setContentTitle("Pavo Game Booster").setContentText("Monitor activo")
                .setSmallIcon(android.R.drawable.ic_menu_info_details).setOngoing(true).build();
    }

    @Override public int onStartCommand(Intent i, int flags, int id) { return START_STICKY; }

    @Override public void onDestroy() {
        handler.removeCallbacks(tick);
        if (wm != null && view != null) try { wm.removeView(view); } catch (Exception ignored) {}
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
