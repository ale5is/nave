package com.pavo.gamebooster;

import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Non-root frame presentation sampler based on MediaProjection + VirtualDisplay + ImageReader.
 * Adapted from AndroidFPSMeter (MIT), Copyright (c) 2025 Subhobhai.
 */
final class ScreenCaptureFpsMonitor {
    interface Listener { void onFps(double fps); }
    private static final String TAG = "PavoScreenFps";
    private static final int WIDTH = 64, HEIGHT = 64;
    private static final long WINDOW_NS = 1_000_000_000L;
    private final Context context;
    private final MediaProjection projection;
    private final Listener listener;
    private final Runnable stoppedListener;
    private final Object lock = new Object();
    private final Deque<Long> timestamps = new ArrayDeque<>();
    private HandlerThread thread;
    private Handler handler;
    private ImageReader reader;
    private VirtualDisplay display;
    private volatile boolean running;
    private boolean released;

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override public void onStop() {
            releaseResources(false);
            if (stoppedListener != null) stoppedListener.run();
        }
    };

    private final Runnable publish = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long now = SystemClock.elapsedRealtimeNanos();
            double fps = 0.0;
            synchronized (lock) {
                while (!timestamps.isEmpty() && now - timestamps.peekFirst() > WINDOW_NS) timestamps.removeFirst();
                if (timestamps.size() >= 2) {
                    long first = timestamps.peekFirst();
                    long last = timestamps.peekLast();
                    if (last > first && now - last < WINDOW_NS) {
                        fps = Math.min(240.0, (timestamps.size() - 1) * 1_000_000_000.0 / (last - first));
                    }
                }
            }
            listener.onFps(fps);
            if (handler != null) handler.postDelayed(this, 500L);
        }
    };

    ScreenCaptureFpsMonitor(Context context, MediaProjection projection, Listener listener, Runnable stoppedListener) {
        this.context = context.getApplicationContext();
        this.projection = projection;
        this.listener = listener;
        this.stoppedListener = stoppedListener;
    }

    synchronized void start() {
        if (running) return;
        try {
            thread = new HandlerThread("PavoScreenFpsCapture");
            thread.start();
            handler = new Handler(thread.getLooper());
            projection.registerCallback(projectionCallback, handler);
            reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(source -> {
                Image image = null;
                try {
                    image = source.acquireLatestImage();
                    if (image != null) {
                        long timestamp = image.getTimestamp();
                        if (timestamp <= 0) timestamp = SystemClock.elapsedRealtimeNanos();
                        synchronized (lock) {
                            timestamps.addLast(timestamp);
                            long cutoff = timestamp - WINDOW_NS;
                            while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) timestamps.removeFirst();
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "No se pudo leer un frame", e);
                } finally {
                    if (image != null) image.close();
                }
            }, handler);
            int density = context.getResources().getDisplayMetrics().densityDpi;
            display = projection.createVirtualDisplay("PavoFPSCapture", WIDTH, HEIGHT, density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);
            if (display == null) throw new IllegalStateException("VirtualDisplay no disponible");
            running = true;
            handler.post(publish);
        } catch (Exception e) {
            Log.e(TAG, "No se pudo iniciar el medidor SIN ROOT", e);
            releaseResources(true);
            throw e;
        }
    }

    void stop() { releaseResources(true); }

    private synchronized void releaseResources(boolean stopProjection) {
        if (released) return;
        released = true;
        running = false;
        Handler h = handler;
        if (h != null) h.removeCallbacksAndMessages(null);
        if (display != null) {
            try { display.release(); } catch (Exception ignored) {}
            display = null;
        }
        if (reader != null) {
            try { reader.close(); } catch (Exception ignored) {}
            reader = null;
        }
        try { projection.unregisterCallback(projectionCallback); } catch (Exception ignored) {}
        if (stopProjection) {
            try { projection.stop(); } catch (Exception ignored) {}
        }
        if (thread != null) {
            try { thread.quitSafely(); } catch (Exception ignored) {}
            thread = null;
        }
        handler = null;
        synchronized (lock) { timestamps.clear(); }
    }
}