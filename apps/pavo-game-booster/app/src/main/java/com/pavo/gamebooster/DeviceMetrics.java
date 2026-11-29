package com.pavo.gamebooster;

import android.content.Context;
import android.os.Build;
import android.app.ActivityManager;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

public final class DeviceMetrics {
    private static long oldTotal = -1, oldIdle = -1;
    private DeviceMetrics() {}

    public static String device() {
        String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : Build.CPU_ABI;
        return Build.MANUFACTURER + " " + Build.MODEL + "\nAndroid " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ") · " + abi;
    }

    public static synchronized String cpu() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/stat"))) {
            String[] p = r.readLine().trim().split("\\s+");
            long total = 0;
            for (int i = 1; i < p.length; i++) total += Long.parseLong(p[i]);
            long idle = Long.parseLong(p[4]) + (p.length > 5 ? Long.parseLong(p[5]) : 0);
            if (oldTotal < 0) { oldTotal = total; oldIdle = idle; return "CPU: muestreando"; }
            long dt = total - oldTotal, di = idle - oldIdle;
            oldTotal = total; oldIdle = idle;
            if (dt <= 0) return "CPU: N/D";
            return "CPU: " + Math.max(0, Math.min(100, Math.round(100f * (dt - di) / dt))) + "%";
        } catch (Exception e) { return "CPU: N/D"; }
    }

    public static String frequency() {
        String[] paths = {
            "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq",
            "/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_cur_freq"
        };
        for (String p : paths) {
            String s = read(p);
            try { if (s != null) return String.format(Locale.US, "CPU0: %.0f MHz", Long.parseLong(s.trim()) / 1000.0); }
            catch (Exception ignored) {}
        }
        return "CPU0: frecuencia N/D";
    }

    public static String memory(Context c) {
        long total = 0, available = 0, free = 0, cached = 0, buffers = 0;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.trim().split("\\s+");
                if (p.length < 2) continue;
                long n = Long.parseLong(p[1]);
                switch (p[0]) {
                    case "MemTotal:": total = n; break;
                    case "MemAvailable:": available = n; break;
                    case "MemFree:": free = n; break;
                    case "Cached:": cached = n; break;
                    case "Buffers:": buffers = n; break;
                }
            }
        } catch (Exception ignored) {}
        if (available == 0) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            ((ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
            if (total == 0) total = mi.totalMem / 1024;
            available = mi.availMem / 1024;
        }
        if (available == 0) available = free + cached + buffers;
        if (total == 0) return "RAM: N/D";
        return String.format(Locale.US, "RAM: %.0f / %.0f MB usados",
                (total - available) / 1024.0, total / 1024.0);
    }

    public static String temperature() {
        File[] zones = new File("/sys/class/thermal").listFiles();
        if (zones == null) return "Temp: N/D";
        double max = -999;
        for (File z : zones) {
            if (!z.getName().startsWith("thermal_zone")) continue;
            String raw = read(new File(z, "temp").getAbsolutePath());
            try {
                double v = Double.parseDouble(raw.trim());
                if (v > 1000) v /= 1000.0;
                if (v > -20 && v < 150) max = Math.max(max, v);
            } catch (Exception ignored) {}
        }
        return max == -999 ? "Temp: N/D" : String.format(Locale.US, "Temp máx.: %.1f °C", max);
    }

    private static long oldGpuBusy = -1, oldGpuTotal = -1;

    public static synchronized String gpu() {
        String kgsl = read("/sys/class/kgsl/kgsl-3d0/gpubusy");
        if (kgsl != null) {
            try {
                String[] values = kgsl.trim().split("\\s+");
                long busy = Long.parseLong(values[0]);
                long total = Long.parseLong(values[1]);
                String load = "GPU: calculando";
                if (oldGpuBusy >= 0 && total > oldGpuTotal) {
                    long db = busy - oldGpuBusy, dt = total - oldGpuTotal;
                    if (dt > 0) load = "GPU: " + Math.max(0, Math.min(100, Math.round(100f * db / dt))) + "%";
                }
                oldGpuBusy = busy;
                oldGpuTotal = total;
                String freq = gpuFrequency();
                return load + (freq == null ? "" : " · " + freq);
            } catch (Exception ignored) {}
        }

        String[] utilizationPaths = {
            "/sys/class/misc/mali0/device/utilization",
            "/sys/devices/platform/mali.0/utilization",
            "/sys/kernel/mali/mali0/utilization"
        };
        for (String path : utilizationPaths) {
            String value = read(path);
            if (value != null) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,3})").matcher(value);
                if (m.find()) {
                    try {
                        int percent = Math.max(0, Math.min(100, Integer.parseInt(m.group(1))));
                        String freq = gpuFrequency();
                        return "GPU: " + percent + "%" + (freq == null ? "" : " · " + freq);
                    } catch (Exception ignored) {}
                }
            }
        }

        String freq = gpuFrequency();
        return freq == null ? "GPU: N/D (kernel sin sensor legible)" : "GPU: carga N/D · " + freq;
    }

    private static String gpuFrequency() {
        String[] paths = {
            "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
            "/sys/class/devfreq/gpufreq/cur_freq",
            "/sys/class/devfreq/gpu/cur_freq",
            "/sys/class/devfreq/mali/cur_freq",
            "/sys/devices/platform/13000000.mali/devfreq/cur_freq"
        };
        for (String path : paths) {
            String value = read(path);
            if (value == null) continue;
            try {
                long raw = Long.parseLong(value.trim());
                double mhz = raw > 100000 ? raw / 1000000.0 : raw / 1000.0;
                if (mhz > 0 && mhz < 5000) return String.format(Locale.US, "GPU %.0f MHz", mhz);
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static String read(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) { return r.readLine(); }
        catch (Exception e) { return null; }
    }
}
