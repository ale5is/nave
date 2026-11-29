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
    private FpsReader() {}

    public static void start() {
        if (timestatsEnabled || !RootShell.isAvailable()) return;
        String result = RootShell.run("dumpsys SurfaceFlinger --timestats -clear -enable", 5000);
        timestatsEnabled = result != null;
    }

    public static void stop() {
        if (!timestatsEnabled) return;
        RootShell.run("dumpsys SurfaceFlinger --timestats -disable", 4000);
        timestatsEnabled = false;
    }

    public static String sample() {
        String dump = RootShell.run("dumpsys window windows", 3500);
        if (dump == null) dump = RootShell.run("dumpsys activity activities", 3500);
        if (dump == null) return "FPS juego: sin permiso para consultar ventana";

        String pkg = packageFromFocus(dump);
        if (pkg == null) return "FPS juego: juego no identificado";

        if (timestatsEnabled) {
            String stats = RootShell.run("dumpsys SurfaceFlinger --timestats -dump", 5000);
            String value = parseTimestats(stats, pkg);
            if (value != null) return value;
        }
        return sampleLatency(pkg);
    }

    private static String parseTimestats(String dump, String pkg) {
        if (dump == null) return null;
        int match = dump.indexOf("packageName = " + pkg);
        if (match < 0) {
            int layer = dump.indexOf("layerName = ");
            while (layer >= 0) {
                int end = dump.indexOf("\\n", layer);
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
            return String.format(Locale.US, "FPS juego: %.1f · SurfaceFlinger Timestats", fps);
        } catch (Exception e) { return null; }
    }

    private static String sampleLatency(String pkg) {
        String list = RootShell.run("dumpsys SurfaceFlinger --list", 3500);
        if (list == null) return "FPS juego: SurfaceFlinger no accesible";
        String layer = null;
        for (String line : list.split("\\n")) {
            if (line.contains(pkg)) {
                layer = line.trim();
                if (line.contains("SurfaceView")) break;
            }
        }
        if (layer == null) return "FPS juego: capa no encontrada (" + pkg + ")";
        String latency = RootShell.run("dumpsys SurfaceFlinger --latency " + quote(layer), 3500);
        if (latency == null) return "FPS juego: --latency no disponible";
        List<Long> times = new ArrayList<>();
        String[] lines = latency.split("\\n");
        for (int i = 1; i < lines.length; i++) {
            String[] col = lines[i].trim().split("\\s+");
            if (col.length < 2) continue;
            try {
                long actual = Long.parseLong(col[1]);
                if (actual > 0) times.add(actual);
            } catch (Exception ignored) {}
        }
        if (times.size() < 3) return "FPS juego: esperando fotogramas";
        Collections.sort(times);
        int from = Math.max(0, times.size() - 60);
        long first = times.get(from), last = times.get(times.size() - 1);
        if (last <= first) return "FPS juego: datos insuficientes";
        double fps = (times.size() - from - 1) * 1_000_000_000.0 / (last - first);
        return String.format(Locale.US, "FPS juego: %.1f · SurfaceFlinger latency (estimado)", fps);
    }

    private static String packageFromFocus(String dump) {
        String[] keys = {"mCurrentFocus", "mFocusedApp", "mResumedActivity", "topResumedActivity"};
        for (String key : keys) {
            int at = dump.indexOf(key);
            if (at < 0) continue;
            Matcher m = PKG.matcher(dump.substring(at, Math.min(dump.length(), at + 500)));
            while (m.find()) {
                String p = m.group();
                if (!p.startsWith("com.android.") && !p.startsWith("android.")) return p;
            }
        }
        return null;
    }

    private static String quote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }
}
