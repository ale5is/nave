package com.pavo.gamebooster;

import android.os.RemoteException;
import android.os.Parcel;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Runs the narrowly-scoped display commands as Android's ADB shell user via Shizuku. */
public final class DisplayCommandService extends IDisplayCommandService.Stub {
    private static final Pattern DISPLAY_COMMAND = Pattern.compile(
            "wm (?:size|density) (?:reset|[0-9]+(?:x[0-9]+)?)");
    private static final Pattern LATENCY_COMMAND = Pattern.compile(
            "dumpsys SurfaceFlinger --latency '[A-Za-z0-9_./:@#()\\[\\] +,=%-]{1,300}'");
    private static final Pattern APP_MAINTENANCE_COMMAND = Pattern.compile(
            "(?:am force-stop --user current|pm clear --user current --cache-only) [A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    private static final String[] FPS_COMMANDS = {
            "dumpsys window windows",
            "dumpsys activity activities",
            "dumpsys SurfaceFlinger --timestats -clear -enable",
            "dumpsys SurfaceFlinger --timestats -disable",
            "dumpsys SurfaceFlinger --timestats -dump",
            "dumpsys SurfaceFlinger --list"
    };

    @Override public String execute(String command, long timeoutMs) throws RemoteException {
        // This service is deliberately ADB/shell-only. Root remains an explicit,
        // separate choice in DisplayTuningActivity.
        if (android.os.Process.myUid() != 2000 || command == null || command.length() > 512) return null;
        if (!"wm size; wm density".equals(command) && !"pm trim-caches 999G".equals(command) && !isFpsCommand(command)
                && !APP_MAINTENANCE_COMMAND.matcher(command).matches()) {
            String[] commands = command.split("&&", -1);
            if (LATENCY_COMMAND.matcher(command).matches()) {
                // SurfaceFlinger layer names are constrained by the expression above.
            } else {
                if (commands.length == 0 || commands.length > 2) return null;
                for (String part : commands) {
                    if (!DISPLAY_COMMAND.matcher(part.trim()).matches()) return null;
                }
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
                    while ((line = reader.readLine()) != null) {
                        if (text.length() < 65536) text.append(line).append('\n');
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
                catch (IllegalThreadStateException stillRunning) {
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

    private boolean isFpsCommand(String command) {
        for (String allowed : FPS_COMMANDS) if (allowed.equals(command)) return true;
        return false;
    }

    // Shizuku's reserved UserService destroy transaction. This is invoked when
    // unbindUserService(..., remove=true) removes Pavo's remote process.
    @Override public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        if (code == 16777115) {
            destroy();
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    @Override public void destroy() {
        System.exit(0);
    }
}
