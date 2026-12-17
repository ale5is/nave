package com.pavo.gamebooster;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class RootShell {
    private static volatile Boolean rootGranted;
    private static volatile boolean useRoot;
    private static final Object ROOT_SESSION_LOCK = new Object();
    private static final AtomicLong COMMAND_SEQUENCE = new AtomicLong();
    private static Process rootProcess;
    private static BufferedWriter rootInput;
    private static BufferedReader rootOutput;

    private RootShell() {}

    public static void setUseRoot(boolean enabled) {
        useRoot = enabled && Boolean.TRUE.equals(rootGranted);
        if (!useRoot) {
            synchronized (ROOT_SESSION_LOCK) { closeRootSessionLocked(); }
        }
    }
    public static boolean isRootMode() { return useRoot; }

    // An explicit user retry may ask Magisk again after a previous denial.
    public static void retryRootAuthorization() {
        synchronized (ROOT_SESSION_LOCK) {
            closeRootSessionLocked();
            rootGranted = null;
        }
    }

    /** Requests Magisk only when called by the explicit app-wide Root toggle. */
    public static boolean requestRootAuthorization() {
        retryRootAuthorization();
        String result = execute("id", 15000, true);
        rootGranted = result != null && result.contains("uid=0");
        if (!rootGranted) {
            synchronized (ROOT_SESSION_LOCK) { closeRootSessionLocked(); }
        }
        return rootGranted;
    }

    /** A passive status check. It never starts su and never opens a Magisk prompt. */
    public static boolean isAvailable() { return useRoot && Boolean.TRUE.equals(rootGranted); }

    public static String run(String command, long timeoutMs) {
        if (!useRoot || !isAvailable()) return null;
        return execute(command, timeoutMs, true);
    }

    // Non-root mode intentionally uses Android's normal shell identity.
    public static String runShell(String command, long timeoutMs) {
        return execute(command, timeoutMs, false);
    }

    private static String execute(String command, long timeoutMs, boolean root) {
        if (root) return executeRootSession(command, timeoutMs);

        Process process = null;
        try {
            process = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            final Process running = process;
            FutureTask<String> output = new FutureTask<>(() -> {
                StringBuilder out = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(running.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null && out.length() < 65536) out.append(line).append('\n');
                }
                return out.toString();
            });
            Thread readerThread = new Thread(output, "PavoShellOutput");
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

    // Keep one granted su shell alive and send commands through it. This prevents
    // a new Magisk su authorization/notification for every FPS sample.
    private static String executeRootSession(String command, long timeoutMs) {
        synchronized (ROOT_SESSION_LOCK) {
            try {
                if (rootProcess == null || !rootProcess.isAlive()
                        || rootInput == null || rootOutput == null) {
                    closeRootSessionLocked();
                    rootProcess = new ProcessBuilder("su", "-c", "sh")
                            .redirectErrorStream(true).start();
                    rootInput = new BufferedWriter(new OutputStreamWriter(rootProcess.getOutputStream()));
                    rootOutput = new BufferedReader(new InputStreamReader(rootProcess.getInputStream()));
                }

                String marker = "__PAVO_ROOT_DONE_" + COMMAND_SEQUENCE.incrementAndGet() + "__:";
                rootInput.write(command);
                rootInput.newLine();
                rootInput.write("pavo_status=$?; printf '\\n" + marker + "%s\\n' \"$pavo_status\"");
                rootInput.newLine();
                rootInput.flush();

                final BufferedReader reader = rootOutput;
                FutureTask<RootCommandResult> output = new FutureTask<>(() -> {
                    StringBuilder out = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith(marker)) {
                            int status = Integer.parseInt(line.substring(marker.length()).trim());
                            return new RootCommandResult(out.toString(), status);
                        }
                        if (out.length() < 65536) out.append(line).append('\n');
                    }
                    throw new IllegalStateException("La sesión ROOT se cerró antes de responder");
                });
                Thread readerThread = new Thread(output, "PavoRootOutput");
                readerThread.setDaemon(true);
                readerThread.start();
                RootCommandResult result = output.get(Math.max(500, timeoutMs), TimeUnit.MILLISECONDS);
                return result.exitCode == 0 ? result.output : null;
            } catch (Exception e) {
                closeRootSessionLocked();
                return null;
            }
        }
    }

    private static void closeRootSessionLocked() {
        try { if (rootInput != null) rootInput.close(); } catch (Exception ignored) {}
        try { if (rootOutput != null) rootOutput.close(); } catch (Exception ignored) {}
        if (rootProcess != null) {
            try { rootProcess.destroy(); } catch (Exception ignored) {}
            if (rootProcess.isAlive()) {
                try { rootProcess.destroyForcibly(); } catch (Exception ignored) {}
            }
        }
        rootInput = null;
        rootOutput = null;
        rootProcess = null;
    }

    private static final class RootCommandResult {
        final String output;
        final int exitCode;
        RootCommandResult(String output, int exitCode) {
            this.output = output;
            this.exitCode = exitCode;
        }
    }
}
