package com.pavo.gamebooster;

import android.content.Context;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.regex.Pattern;

/**
 * Plain TCP ADB client for legacy Android builds which expose adbd on loopback
 * (normally port 5555). It is deliberately independent of Kadb, whose TLS
 * Wireless-debugging flow is reserved for Android 11+.
 *
 * All connections are restricted to 127.0.0.1. The RSA identity is private to
 * Pavo and persisted in app-internal storage. This client never enables adbd,
 * changes debugging settings, or attempts Root.
 */
public final class LegacyAdbClient {
    private static final String TAG = "PavoLegacyAdb";
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_WRTE = 0x45545257;
    private static final int A_CLSE = 0x45534c43;
    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_PUBLIC_KEY = 3;
    private static final int[] PORTS = {5555, 5556, 5557, 5558};
    private static final long RETRY_DELAY_MS = 30000L;
    private static final Pattern DISPLAY = Pattern.compile("wm (?:size|density) (?:reset|[0-9]+(?:x[0-9]+)?)");
    private static final Pattern APP_COMMAND = Pattern.compile(
            "(?:am force-stop --user current|pm clear --user current --cache-only) [A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");
    private static final Pattern LATENCY = Pattern.compile(
            "dumpsys SurfaceFlinger --latency '[A-Za-z0-9_./:@#()\\[\\] +,=%-]{1,300}'");
    private static final String[] FPS_COMMANDS = {
            "dumpsys window windows", "dumpsys activity activities",
            "dumpsys SurfaceFlinger --timestats -clear -enable",
            "dumpsys SurfaceFlinger --timestats -disable",
            "dumpsys SurfaceFlinger --timestats -dump", "dumpsys SurfaceFlinger --list"
    };

    private static final Object LOCK = new Object();
    private static Context appContext;
    private static Socket socket;
    private static DataInputStream input;
    private static OutputStream output;
    private static int nextLocalId = 1;
    private static long lastAttemptAt;
    private static String lastError = "ADB local todavía no se ha comprobado.";

    private LegacyAdbClient() {}

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= 21 && Build.VERSION.SDK_INT < 30;
    }

    public static void initialize(Context context) {
        if (context != null) appContext = context.getApplicationContext();
    }

    public static boolean isConnected() {
        synchronized (LOCK) {
            return socket != null && socket.isConnected() && !socket.isClosed()
                    && input != null && output != null;
        }
    }

    /** Connects to the local ADB daemon, prompting for this app's RSA key if needed. */
    public static String connect(Context context) {
        initialize(context);
        synchronized (LOCK) {
            if (socket != null && socket.isConnected() && !socket.isClosed()) {
                try {
                    String identity = shellLocked("id", 5000);
                    if (identity != null && Pattern.compile("(?:^|\\s)uid=2000(?:\\(|\\s|$)")
                            .matcher(identity).find()) return null;
                } catch (Exception ignored) { }
                // ADB can leave a locally connected Socket object after adbd
                // has restarted. Probe the shell and discard stale sessions
                // before trying the same persisted RSA identity again.
                closeLocked();
            }
            lastAttemptAt = 0;
        }
        return connect(true);
    }

    public static String connect() {
        return connect(false);
    }

    private static String connect(boolean forceRetry) {
        if (!isSupported()) return "ADB TCP local de compatibilidad solo se usa en Android 5–10.";
        synchronized (LOCK) {
            if (socket != null && socket.isConnected() && !socket.isClosed()) return null;
            long now = System.currentTimeMillis();
            if (!forceRetry && lastError != null && lastAttemptAt != 0
                    && now - lastAttemptAt < RETRY_DELAY_MS) return lastError;
            lastAttemptAt = now;
            closeLocked();
            if (appContext == null) {
                lastError = "No se inicializó el contexto de Pavo.";
                return lastError;
            }
            for (int port : PORTS) {
                Socket candidate = new Socket();
                try {
                    candidate.connect(new InetSocketAddress("127.0.0.1", port), 2500);
                    candidate.setTcpNoDelay(true);
                    // Match the tested Philips diagnostic's handshake timeout.
                    candidate.setSoTimeout(10000);
                    DataInputStream candidateInput = new DataInputStream(candidate.getInputStream());
                    OutputStream candidateOutput = candidate.getOutputStream();
                    sendPacket(candidateOutput, A_CNXN, 0x01000000, 4096,
                            "host::\0".getBytes(StandardCharsets.UTF_8));
                    Packet packet = readPacket(candidateInput);
                    if (packet.command != A_AUTH || packet.arg0 != AUTH_TOKEN || packet.payload.length != 20) {
                        throw new java.io.IOException("El puerto no respondió con AUTH_TOKEN ADB estándar.");
                    }
                    KeyPair identity = loadOrCreateIdentity(appContext);
                    sendPacket(candidateOutput, A_AUTH, AUTH_SIGNATURE, 0, signToken(identity, packet.payload));
                    packet = readPacket(candidateInput);
                    if (packet.command == A_AUTH && packet.arg0 == AUTH_TOKEN) {
                        sendPacket(candidateOutput, A_AUTH, AUTH_PUBLIC_KEY, 0,
                                encodePublicKey((RSAPublicKey) identity.getPublic()));
                        candidate.setSoTimeout(60000);
                        long deadline = System.currentTimeMillis() + 60000;
                        boolean accepted = false;
                        while (System.currentTimeMillis() < deadline) {
                            packet = readPacket(candidateInput);
                            if (packet.command == A_CNXN) { accepted = true; break; }
                            if (packet.command == A_AUTH && packet.arg0 == AUTH_TOKEN && packet.payload.length == 20) {
                                sendPacket(candidateOutput, A_AUTH, AUTH_SIGNATURE, 0, signToken(identity, packet.payload));
                            }
                        }
                        if (!accepted) throw new java.net.SocketTimeoutException("No se autorizó la clave RSA de Pavo.");
                    } else if (packet.command != A_CNXN) {
                        throw new java.io.IOException("El daemon no confirmó la autenticación ADB.");
                    }

                    socket = candidate;
                    input = candidateInput;
                    output = candidateOutput;
                    nextLocalId = 1;
                    // Match the exact identity query already exercised by the
                    // Philips diagnostic APK. Older Android toolbox builds do
                    // not all expose the same `id -u` options as newer toybox.
                    String identityText = shellLocked("id", 10000);
                    if (identityText == null || !Pattern.compile("(?:^|\\s)uid=2000(?:\\(|\\s|$)")
                            .matcher(identityText).find()) {
                        closeLocked();
                        throw new SecurityException("ADB no devolvió UID shell 2000; Pavo rechazó la sesión.");
                    }
                    candidate.setSoTimeout(10000);
                    lastError = null;
                    Log.i(TAG, "Authenticated local ADB loopback session on port " + port + " as shell UID 2000");
                    return null;
                } catch (Exception error) {
                    try { candidate.close(); } catch (Exception ignored) {}
                    closeLocked();
                    lastError = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                }
            }
            Log.i(TAG, "No usable local ADB endpoint: " + lastError);
            return lastError;
        }
    }

    /** Executes only commands required by Pavo's display, app-manager and FPS features. */
    public static String execute(String command, long timeoutMs) {
        if (!isSupported()) return null;
        synchronized (LOCK) {
            if (socket == null || socket.isClosed() || !isAllowed(command)) return null;
            try {
                return shellLocked(command, timeoutMs);
            } catch (Exception error) {
                Log.w(TAG, "Local ADB command failed; closing the stale session", error);
                closeLocked();
                lastError = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                return null;
            }
        }
    }

    public static void disconnect() {
        synchronized (LOCK) {
            closeLocked();
            lastAttemptAt = 0;
            lastError = "ADB local desconectado por Pavo.";
        }
    }

    private static String shellLocked(String command, long timeoutMs) throws Exception {
        if (socket == null || socket.isClosed()) throw new java.io.IOException("ADB local no está conectado.");
        int localId = nextLocalId++;
        // Keep the exact legacy `shell:` service and raw-output behavior used
        // by the already-tested Philips diagnostic. Do not add a shell-v2
        // exit marker: Android 5's old adbd/toolbox path is the compatibility
        // target and the diagnostic did not need that extension.
        byte[] service = ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8);
        sendPacket(output, A_OPEN, localId, 0, service);
        int remoteId = -1;
        boolean opened = false;
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        long timeoutLimit = "pm trim-caches 999G".equals(command) ? 120000 : 20000;
        long effectiveTimeout = Math.max(1000, Math.min(timeoutMs, timeoutLimit));
        socket.setSoTimeout((int) effectiveTimeout);
        long deadline = System.currentTimeMillis() + effectiveTimeout;
        while (System.currentTimeMillis() < deadline) {
            Packet packet = readPacket(input);
            if (packet.command == A_OKAY) {
                if (packet.arg1 == localId) { remoteId = packet.arg0; opened = true; }
            } else if (packet.command == A_WRTE) {
                if (remoteId == -1) remoteId = packet.arg0;
                if (packet.arg0 != remoteId || packet.arg1 != localId)
                    throw new java.io.IOException("IDs de canal ADB inesperados.");
                if (result.size() + packet.payload.length > 262144)
                    throw new java.io.IOException("La respuesta shell superó 256 KiB.");
                result.write(packet.payload);
                sendPacket(output, A_OKAY, localId, remoteId, new byte[0]);
            } else if (packet.command == A_CLSE) {
                if (remoteId == -1) remoteId = packet.arg0;
                if (packet.arg1 == localId) {
                    sendPacket(output, A_CLSE, localId, remoteId, new byte[0]);
                    if (!opened) throw new java.io.IOException("adbd rechazó el canal shell.");
                    socket.setSoTimeout(10000);
                    return new String(result.toByteArray(), StandardCharsets.UTF_8).trim();
                }
            } else if (packet.command != A_CNXN) {
                throw new java.io.IOException("Paquete ADB inesperado durante shell: 0x"
                        + Integer.toHexString(packet.command));
            }
        }
        throw new java.net.SocketTimeoutException("Timeout ejecutando comando ADB local.");
    }

    private static boolean isAllowed(String command) {
        if (command == null || command.length() > 512) return false;
        if ("id".equals(command) || "wm size; wm density".equals(command)
                || "pm trim-caches 999G".equals(command)) return true;
        for (String allowed : FPS_COMMANDS) if (allowed.equals(command)) return true;
        if (APP_COMMAND.matcher(command).matches() || LATENCY.matcher(command).matches()) return true;
        String[] parts = command.split("&&", -1);
        if (parts.length == 0 || parts.length > 2) return false;
        for (String part : parts) if (!DISPLAY.matcher(part.trim()).matches()) return false;
        return true;
    }

    private static KeyPair loadOrCreateIdentity(Context context) throws Exception {
        File directory = new File(context.getFilesDir(), "legacy-adb-identity");
        if (!directory.exists() && !directory.mkdirs()) throw new java.io.IOException("No se pudo crear la identidad ADB privada.");
        File privateFile = new File(directory, "adb-rsa.pk8");
        File publicFile = new File(directory, "adb-rsa.pub");
        KeyFactory factory = KeyFactory.getInstance("RSA");
        if (privateFile.isFile() && publicFile.isFile()) {
            return new KeyPair(factory.generatePublic(new X509EncodedKeySpec(readAll(publicFile))),
                    factory.generatePrivate(new PKCS8EncodedKeySpec(readAll(privateFile))));
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        writePrivate(privateFile, pair.getPrivate().getEncoded());
        writePrivate(publicFile, pair.getPublic().getEncoded());
        return pair;
    }

    private static byte[] signToken(KeyPair pair, byte[] token) throws Exception {
        Signature signature = Signature.getInstance("SHA1withRSA");
        signature.initSign(pair.getPrivate());
        signature.update(token);
        return signature.sign();
    }

    private static byte[] encodePublicKey(RSAPublicKey key) throws Exception {
        final int words = 64;
        final int bytes = words * 4;
        BigInteger modulus = key.getModulus();
        BigInteger two32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0 = modulus.and(two32.subtract(BigInteger.ONE));
        BigInteger n0inv = n0.modInverse(two32).negate().mod(two32);
        BigInteger rr = BigInteger.ONE.shiftLeft(words * 64).mod(modulus);
        ByteBuffer buffer = ByteBuffer.allocate(4 + 4 + bytes + bytes + 4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(words).putInt(n0inv.intValue());
        putLittleEndian(buffer, modulus, bytes);
        putLittleEndian(buffer, rr, bytes);
        buffer.putInt(key.getPublicExponent().intValue());
        String encoded = Base64.encodeToString(buffer.array(), Base64.NO_WRAP) + " pavo-game-booster@android\0";
        return encoded.getBytes(StandardCharsets.UTF_8);
    }

    private static void putLittleEndian(ByteBuffer buffer, BigInteger value, int length) {
        byte[] big = value.toByteArray();
        int start = big.length > 1 && big[0] == 0 ? 1 : 0;
        for (int i = 0; i < length; i++) {
            int source = big.length - 1 - i;
            buffer.put(i < big.length - start ? big[source] : (byte) 0);
        }
    }

    private static void sendPacket(OutputStream stream, int command, int arg0, int arg1, byte[] payload) throws Exception {
        int checksum = 0;
        for (byte value : payload) checksum += value & 0xff;
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(command).putInt(arg0).putInt(arg1).putInt(payload.length)
                .putInt(checksum).putInt(command ^ 0xffffffff);
        stream.write(header.array());
        if (payload.length > 0) stream.write(payload);
        stream.flush();
    }

    private static Packet readPacket(DataInputStream stream) throws Exception {
        byte[] header = new byte[24];
        stream.readFully(header);
        ByteBuffer buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = buffer.getInt();
        int arg0 = buffer.getInt();
        int arg1 = buffer.getInt();
        int length = buffer.getInt();
        int checksum = buffer.getInt();
        int magic = buffer.getInt();
        if (length < 0 || length > 1024 * 1024 || magic != (command ^ 0xffffffff))
            throw new java.io.IOException("Cabecera ADB inválida.");
        byte[] payload = new byte[length];
        if (length > 0) stream.readFully(payload);
        int actual = 0;
        for (byte value : payload) actual += value & 0xff;
        if (actual != checksum) throw new java.io.IOException("Checksum ADB incorrecto.");
        return new Packet(command, arg0, arg1, payload);
    }

    private static byte[] readAll(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }

    private static void writePrivate(File file, byte[] bytes) throws Exception {
        File temporary = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temporary)) { out.write(bytes); out.flush(); out.getFD().sync(); }
        if (file.exists() && !file.delete()) throw new java.io.IOException("No se pudo reemplazar la identidad ADB.");
        if (!temporary.renameTo(file)) throw new java.io.IOException("No se pudo guardar la identidad ADB.");
    }

    private static void closeLocked() {
        try { if (input != null) input.close(); } catch (Exception ignored) {}
        try { if (output != null) output.close(); } catch (Exception ignored) {}
        try { if (socket != null) socket.close(); } catch (Exception ignored) {}
        input = null;
        output = null;
        socket = null;
        nextLocalId = 1;
    }

    private static final class Packet {
        final int command, arg0, arg1;
        final byte[] payload;
        Packet(int command, int arg0, int arg1, byte[] payload) {
            this.command = command; this.arg0 = arg0; this.arg1 = arg1; this.payload = payload;
        }
    }
}
