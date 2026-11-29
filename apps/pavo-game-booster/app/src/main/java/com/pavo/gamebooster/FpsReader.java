package com.pavo.gamebooster;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FpsReader {
    private static final Pattern PKG = Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    private FpsReader() {}

    public static String sample() {
        String dump = RootShell.run("dumpsys window windows", 3500);
        if (dump == null) dump = RootShell.run("dumpsys activity activities", 3500);
        if (dump == null) return "FPS juego: sin permiso para consultar ventana";

        String pkg = packageFromFocus(dump);
        if (pkg == null) return "FPS juego: no se identificó la app en primer plano";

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
        return String.format(Locale.US, "FPS juego: %.1f · SurfaceFlinger latency", fps);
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
