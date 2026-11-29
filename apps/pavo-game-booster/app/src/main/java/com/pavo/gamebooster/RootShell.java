package com.pavo.gamebooster;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

public final class RootShell {
    private static volatile Boolean rootGranted;
    private RootShell() {}

    public static boolean isAvailable() {
        if (rootGranted != null) return rootGranted;
        synchronized (RootShell.class) {
            if (rootGranted == null) {
                String result = execute("id", 2500);
                rootGranted = result != null && result.contains("uid=0");
            }
            return rootGranted;
        }
    }

    public static String run(String command, long timeoutMs) {
        if (!isAvailable()) return null;
        return execute(command, timeoutMs);
    }

    private static String execute(String command, long timeoutMs) {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null && out.length() < 65536) out.append(line).append('\\n');
            }
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return null;
            }
            return process.exitValue() == 0 ? out.toString() : null;
        } catch (Exception e) {
            if (process != null) process.destroyForcibly();
            return null;
        }
    }
}
