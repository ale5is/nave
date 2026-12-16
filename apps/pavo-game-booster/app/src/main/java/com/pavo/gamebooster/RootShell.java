package com.pavo.gamebooster;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class RootShell {
    private static volatile Boolean rootGranted;
    private RootShell() {}

    public static boolean isAvailable() {
        if (rootGranted != null) return rootGranted;
        synchronized (RootShell.class) {
            if (rootGranted == null) {
                String result = execute("id", 15000, true);
                rootGranted = result != null && result.contains("uid=0");
            }
            return rootGranted;
        }
    }

    public static String run(String command, long timeoutMs) {
        Boolean known = rootGranted;
        if (Boolean.FALSE.equals(known)) return null;
        String result = execute(command, timeoutMs, true);
        if (known == null) rootGranted = result != null;
        return result;
    }

    // dumpsys FPS diagnostics are available to Android's shell user on supported builds;
    // do not request superuser access every few seconds just to read frame statistics.
    public static String runShell(String command, long timeoutMs) {
        return execute(command, timeoutMs, false);
    }

    private static String execute(String command, long timeoutMs, boolean root) {
        Process process = null;
        try {
            process = root
                    ? new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
                    : new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            final Process running = process;
            FutureTask<String> output = new FutureTask<>(() -> {
                StringBuilder out = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(running.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null && out.length() < 65536) out.append(line).append('\n');
                }
                return out.toString();
            });
            Thread readerThread = new Thread(output, root ? "PavoRootOutput" : "PavoShellOutput");
            readerThread.setDaemon(true);
            readerThread.start();
            long deadline = System.currentTimeMillis() + timeoutMs;
            boolean finished = false;
            while (System.currentTimeMillis() < deadline) {
                try { process.exitValue(); finished = true; break; }
                catch (IllegalThreadStateException runningProcess) {
                    try { Thread.sleep(50); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); process.destroy(); return null; }
                }
            }
            if (!finished) { process.destroy(); return null; }
            if (process.exitValue() != 0) return null;
            return output.get(500, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            if (process != null) process.destroy();
            return null;
        }
    }
}
