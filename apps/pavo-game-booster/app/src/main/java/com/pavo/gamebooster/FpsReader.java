package com.pavo.gamebooster;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FpsReader {
    private static final Pattern PKG = Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    private static final Pattern AVG = Pattern.compile("averageFPS\\s*=\\s*([0-9]+(?:\\.[0-9]+)?)");
    private static volatile boolean timestatsEnabled;
    private static volatile boolean timestatsRootMode;
    private static volatile long lastSampleAt;
    private static volatile String lastSample = "FPS: esperando datos del juego";
    private FpsReader() {}

    public static void start() {
        if (!RootShell.isRootMode() && LegacyAdbClient.isSupported() && !LegacyAdbClient.isConnected()) {
            LegacyAdbClient.connect();
        }
        if ((!RootShell.isRootMode() && !ShizukuCommandClient.isConnected()) || timestatsEnabled) return;
        boolean rootMode = RootShell.isRootMode();
        String result = runCommand("dumpsys SurfaceFlinger --timestats -clear -enable", 5000, rootMode);
        timestatsEnabled = result != null;
        timestatsRootMode = rootMode;
    }

    public static void stop() {
        if (!timestatsEnabled) return;
        runCommand("dumpsys SurfaceFlinger --timestats -disable", 4000, timestatsRootMode);
        timestatsEnabled = false;
        timestatsRootMode = false;
    }

    public static synchronized String sample() {
        long now = System.currentTimeMillis();
        if (now - lastSampleAt < 900) return lastSample;
        lastSampleAt = now;

        if (!RootShell.isRootMode() && LegacyAdbClient.isSupported() && !LegacyAdbClient.isConnected()) {
            LegacyAdbClient.connect();
        }
        if (!RootShell.isRootMode() && !ShizukuCommandClient.isConnected()) {
            lastSample = AdbCompat.isSupported()
                    ? "FPS: conecta ADB integrado en Pavo (sin Root)"
                    : android.os.Build.VERSION.SDK_INT >= 24
                        ? "FPS: ADB local no disponible; conecta Shizuku"
                        : "FPS: ADB local no disponible; requiere Root";
            return lastSample;
        }

        String window = runCommand("dumpsys window windows", 3500);
        String pkg = packageFromFocus(window);
        if (pkg == null) {
            String activities = runCommand("dumpsys activity activities", 3500);
            pkg = packageFromFocus(activities);
        }
        if (pkg == null) {
            lastSample = "FPS: no se pudo identificar la app en primer plano";
            return lastSample;
        }

        if (timestatsEnabled) {
            String stats = runCommand("dumpsys SurfaceFlinger --timestats -dump", 5000);
            String value = parseTimestats(stats, pkg);
            if (value != null) { lastSample = value; return value; }
        }
        String value = sampleLatency(pkg);
        lastSample = value;
        return value;
    }

    private static String parseTimestats(String dump, String pkg) {
        if (dump == null) return null;
        int match = dump.indexOf("packageName = " + pkg);
        if (match < 0) {
            int layer = dump.indexOf("layerName = ");
            while (layer >= 0) {
                int end = dump.indexOf("\n", layer);
                String name = dump.substring(layer, end < 0 ? dump.length() : end);
                if (name.contains(pkg)) { match = layer; break; }
                layer = dump.indexOf("layerName = ", end < 0 ? dump.length() : end);
            }
        }
        if (match < 0) return null;
        int start = dump.lastIndexOf("layerName = ", match);
        if (start < 0) start = match;
        int end = dump.indexOf("layerName = ", match + 1);
        if (end < 0) end = Math.min(dump.length(), match + 5000);
        Matcher m = AVG.matcher(dump.substring(start, end));
        if (!m.find()) return null;
        try {
            double fps = Double.parseDouble(m.group(1));
            if (fps < 0 || fps > 1000) return null;
            return String.format(Locale.US, "FPS %.1f", fps);
        } catch (Exception e) { return null; }
    }

    private static String sampleLatency(String pkg) {
        String list = runCommand("dumpsys SurfaceFlinger --list", 3500);
        if (list == null) return "FPS: SurfaceFlinger no accesible";
        String layer = null;
        for (String line : list.split("\n")) {
            if (line.contains(pkg)) {
                if (layer == null) layer = line.trim();
                if (line.contains("SurfaceView")) { layer = line.trim(); break; }
            }
        }
        if (layer == null) return "FPS: no se encontró una capa medible";
        String latency = runCommand("dumpsys SurfaceFlinger --latency " + quote(layer), 3500);
        if (latency == null) return "FPS: lectura de fotogramas no permitida";
        List<Long> times = new ArrayList<>();
        String[] lines = latency.split("\n");
        // SurfaceFlinger columns: desiredPresentTime, actualPresentTime, frameReadyTime.
        // Use actualPresentTime (column 2), not desiredPresentTime (column 1).
        for (int i = 1; i < lines.length; i++) {
            String[] col = lines[i].trim().split("\\s+");
            if (col.length < 3) continue;
            try {
                long actual = Long.parseLong(col[1]);
                if (actual > 0) times.add(actual);
            } catch (Exception ignored) {}
        }
        if (times.size() < 3) return "FPS: esperando fotogramas";
        Collections.sort(times);
        List<Long> unique = new ArrayList<>();
        for (Long t : times) if (unique.isEmpty() || !unique.get(unique.size()-1).equals(t)) unique.add(t);
        int from = Math.max(0, unique.size() - 61);
        long first = unique.get(from), last = unique.get(unique.size() - 1);
        if (last <= first) return "FPS: datos insuficientes";
        double fps = (unique.size() - from - 1) * 1_000_000_000.0 / (last - first);
        if (fps < 0 || fps > 1000) return "FPS: datos no válidos";
        return String.format(Locale.US, "FPS %.1f", fps);
    }

    private static String packageFromFocus(String dump) {
        if (dump == null) return null;
        String[] keys = {"mCurrentFocus", "mFocusedApp", "mResumedActivity", "topResumedActivity", "ResumedActivity"};
        for (String key : keys) {
            int at = dump.indexOf(key);
            if (at < 0) continue;
            Matcher m = PKG.matcher(dump.substring(at, Math.min(dump.length(), at + 1000)));
            while (m.find()) {
                String p = m.group();
                if (!p.startsWith("com.android.") && !p.equals("android") && !p.startsWith("com.google.android.permissioncontroller"))
                    return p;
            }
        }
        return null;
    }

    private static String runCommand(String command, long timeoutMs) {
        return runCommand(command, timeoutMs, RootShell.isRootMode());
    }

    private static String runCommand(String command, long timeoutMs, boolean rootMode) {
        if (rootMode) return RootShell.run(command, timeoutMs);
        return ShizukuCommandClient.execute(command, timeoutMs);
    }

    private static String quote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }
}
