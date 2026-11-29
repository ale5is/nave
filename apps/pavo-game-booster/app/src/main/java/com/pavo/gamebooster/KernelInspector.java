package com.pavo.gamebooster;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;

public final class KernelInspector {
    private KernelInspector() {}

    public static String cpuPolicies() {
        List<File> policies = new ArrayList<>();
        File policyRoot = new File("/sys/devices/system/cpu/cpufreq");
        File[] policyDirs = policyRoot.listFiles();
        if (policyDirs != null) {
            for (File f : policyDirs) if (f.isDirectory() && f.getName().startsWith("policy")) policies.add(f);
        }
        if (policies.isEmpty()) {
            File[] cpus = new File("/sys/devices/system/cpu").listFiles();
            if (cpus != null) {
                for (File cpu : cpus) {
                    if (!cpu.getName().matches("cpu[0-9]+")) continue;
                    File cpufreq = new File(cpu, "cpufreq");
                    if (cpufreq.isDirectory()) { policies.add(cpufreq); break; }
                }
            }
        }
        if (policies.isEmpty()) return "CPU policy: N/D (sysfs no expuesto)";

        StringBuilder out = new StringBuilder();
        for (File dir : policies) {
            String governor = read(new File(dir, "scaling_governor"));
            String available = read(new File(dir, "scaling_available_governors"));
            String min = read(new File(dir, "scaling_min_freq"));
            String max = read(new File(dir, "scaling_max_freq"));
            String cur = read(new File(dir, "scaling_cur_freq"));
            out.append(dir.getName()).append(": governor=").append(value(governor))
                    .append(", actual=").append(mhz(cur))
                    .append(", rango=").append(mhz(min)).append("-").append(mhz(max))
                    .append(" MHz");
            if (available != null) out.append(", disponibles=").append(available.trim());
            out.append('\n');
        }
        return out.toString().trim();
    }

    private static String read(File file) {
        try (BufferedReader r = new BufferedReader(new FileReader(file))) { return r.readLine(); }
        catch (Exception e) { return null; }
    }

    private static String value(String s) { return s == null ? "N/D" : s.trim(); }

    private static String mhz(String s) {
        try { return String.format(java.util.Locale.US, "%.0f", Long.parseLong(s.trim()) / 1000.0); }
        catch (Exception e) { return "N/D"; }
    }
}
