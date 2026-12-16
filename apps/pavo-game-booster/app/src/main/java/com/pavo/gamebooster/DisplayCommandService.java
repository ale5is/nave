package com.pavo.gamebooster;

import android.os.RemoteException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Runs the narrowly-scoped display commands as Android's ADB shell user via Shizuku. */
public final class DisplayCommandService extends IDisplayCommandService.Stub {
    private static final Pattern DISPLAY_COMMAND = Pattern.compile(
            "wm (?:size|density) (?:reset|[0-9]+(?:x[0-9]+)?)");

    @Override public String execute(String command, long timeoutMs) throws RemoteException {
        // This service is deliberately ADB/shell-only. Root remains an explicit,
        // separate choice in DisplayTuningActivity.
        if (android.os.Process.myUid() != 2000 || command == null || command.length() > 160) return null;
        if (!"wm size; wm density".equals(command)) {
            String[] commands = command.split("&&", -1);
            if (commands.length == 0 || commands.length > 2) return null;
            for (String part : commands) {
                if (!DISPLAY_COMMAND.matcher(part.trim()).matches()) return null;
            }
        }

        Process process = null;
        try {
            process = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            final Process running = process;
            FutureTask<String> output = new FutureTask<>(() -> {
                StringBuilder text = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(running.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null && text.length() < 8192) {
                        text.append(line).append('\n');
                    }
                }
                return text.toString();
            });
            Thread reader = new Thread(output, "PavoDisplayShellOutput");
            reader.setDaemon(true);
            reader.start();
            long deadline = System.currentTimeMillis() + Math.max(500, Math.min(timeoutMs, 15000));
            boolean finished = false;
            while (System.currentTimeMillis() < deadline) {
                try { process.exitValue(); finished = true; break; }
                catch (IllegalThreadStateException running) {
                    try { Thread.sleep(40); }
                    catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        process.destroy();
                        return null;
                    }
                }
            }
            if (!finished) { process.destroy(); return null; }
            if (process.exitValue() != 0) return null;
            return output.get(1, TimeUnit.SECONDS);
        } catch (Exception e) {
            if (process != null) process.destroy();
            return null;
        }
    }

    @Override public void destroy() {
        System.exit(0);
    }
}
