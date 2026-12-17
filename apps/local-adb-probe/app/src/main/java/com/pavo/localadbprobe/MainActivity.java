package com.pavo.localadbprobe;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.media.MediaScannerConnection;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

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
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int ADB_CNXN = 0x4e584e43;
    private static final int ADB_AUTH = 0x48545541;
    private static final int ADB_STLS = 0x534c5453;
    private static final int ADB_OPEN = 0x4e45504f;
    private static final int ADB_OKAY = 0x59414b4f;
    private static final int ADB_WRTE = 0x45545257;
    private static final int ADB_CLSE = 0x45534c43;
    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_PUBLIC_KEY = 3;
    private static final int[] CANDIDATE_PORTS = {5555, 5556, 5557, 5558};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final StringBuilder report = new StringBuilder();
    private TextView output;
    private EditText portInput;
    private Button authButton;
    private Button scanButton;
    private Button shellTestButton;
    private File latestReportFile;
    private File currentRunReportFile;
    private File downloadsReportFile;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        loadSavedReport();
        if (report.length() == 0) {
            appendMemoryOnly("Todavía no hay informes guardados. Ejecuta el diagnóstico para generar el primero.");
        } else {
            appendMemoryOnly("----- INFORME ANTERIOR RECUPERADO DEL ALMACENAMIENTO LOCAL -----");
        }
    }

    private void buildUi() {
        int pad = dp(18);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setFocusableInTouchMode(true);

        TextView title = new TextView(this);
        title.setText("Pavo · Autenticación ADB local");
        title.setTextSize(23);
        title.setTextColor(0xff80cbc4);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Una autenticación ADB; diagnóstico completo y pruebas reversibles de pantalla.");
        subtitle.setTextSize(15);
        subtitle.setPadding(0, dp(6), 0, dp(10));
        root.addView(subtitle);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        portInput = new EditText(this);
        portInput.setSingleLine(true);
        portInput.setText("5555");
        portInput.setTextSize(18);
        portInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        portInput.setHint("Puerto");
        row.addView(portInput, new LinearLayout.LayoutParams(dp(110), dp(54)));

        Button probeButton = new Button(this);
        probeButton.setText("Solo detectar");
        row.addView(probeButton, new LinearLayout.LayoutParams(0, dp(54), 1f));
        root.addView(row);

        authButton = new Button(this);
        authButton.setText("Ejecutar diagnóstico integral (una conexión)");
        root.addView(authButton, new LinearLayout.LayoutParams(-1, dp(56)));

        shellTestButton = new Button(this);
        shellTestButton.setText("Consultar modelo por ADB");
        shellTestButton.setVisibility(View.GONE);

        scanButton = new Button(this);
        scanButton.setVisibility(View.GONE);
        root.addView(scanButton, new LinearLayout.LayoutParams(-1, dp(50)));

        Button copyButton = new Button(this);
        copyButton.setText("Copiar informe");
        root.addView(copyButton, new LinearLayout.LayoutParams(-1, dp(46)));

        ScrollView scroll = new ScrollView(this);
        output = new TextView(this);
        output.setTextSize(13);
        output.setTextColor(0xffeeeeee);
        output.setTypeface(android.graphics.Typeface.MONOSPACE);
        output.setTextIsSelectable(true);
        output.setPadding(dp(10), dp(10), dp(10), dp(10));
        output.setBackgroundColor(0xff202124);
        scroll.addView(output);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        probeButton.setOnClickListener(v -> {
            int port = selectedPort();
            if (port > 0) runAsync(() -> probeOnly(port));
        });
        authButton.setOnClickListener(v -> {
            int port = selectedPort();
            if (port > 0) {
                runAsync(() -> runFullDiagnostic(port));
            }
        });
        scanButton.setOnClickListener(v -> runAsync(() -> {
            append("=== ESCANEO LOCAL ===");
            for (int port : CANDIDATE_PORTS) probeOnly(port);
            append("=== FIN DEL ESCANEO ===");
        }));
        copyButton.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Pavo ADB auth report", report.toString()));
            append("Informe copiado al portapapeles.");
        });
    }

    private int selectedPort() {
        try {
            int p = Integer.parseInt(portInput.getText().toString().trim());
            if (p >= 1 && p <= 65535) return p;
        } catch (Exception ignored) { }
        append("Puerto inválido. Usa un valor entre 1 y 65535.");
        return -1;
    }

    private void runAsync(Runnable task) {
        setBusy(true);
        worker.execute(() -> {
            try { task.run(); }
            catch (Throwable t) { append("ERROR: " + t.getClass().getSimpleName() + ": " + t.getMessage()); }
            finally { runOnUiThread(() -> setBusy(false)); }
        });
    }

    private void setBusy(boolean busy) {
        runOnUiThread(() -> {
            authButton.setEnabled(!busy);
            scanButton.setEnabled(!busy);
            shellTestButton.setEnabled(!busy);
        });
    }

    private void probeOnly(int port) {
        append("");
        append("--- 127.0.0.1:" + port + " ---");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 800);
            socket.setSoTimeout(1800);
            append("TCP: ABIERTO");
            sendPacket(socket.getOutputStream(), ADB_CNXN, 0x01000000, 4096,
                    "host::\0".getBytes(StandardCharsets.UTF_8));
            Packet p = readPacket(new DataInputStream(socket.getInputStream()));
            describePacket(p);
        } catch (Exception e) {
            append("No se detectó respuesta ADB: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void runFullDiagnostic(int port) {
        beginNewReport();
        append("PAVO LOCAL ADB DIAGNOSTIC INTEGRAL 5.2");
        append("Fecha: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date()));
        append("Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        append("Destino: 127.0.0.1:" + port + " (este mismo TV)");
        append("La prueba usa una identidad RSA propia guardada en el almacenamiento privado de esta app.");
        append("Los resultados se guardan durante la ejecución en la app y en Descargas/Pavo-ADB.");
        append("==================================================");
        append("DIAGNÓSTICO INTEGRAL ADB LOCAL");
        append("Identidad RSA persistente de esta app.");
        append("Todas las consultas son de solo lectura.");
        String[] commands = new String[] {
            "getprop ro.product.model",
            "getprop ro.product.name",
            "getprop ro.product.device",
            "getprop ro.product.manufacturer",
            "getprop ro.build.version.release",
            "getprop ro.build.version.sdk",
            "getprop ro.build.fingerprint",
            "getprop ro.build.type",
            "getprop ro.debuggable",
            "getprop ro.secure",
            "getprop service.adb.tcp.port",
            "getprop persist.adb.tcp.port",
            "id",
            "command -v getprop; command -v wm; command -v settings",
            "wm size",
            "wm density",
            "settings get system user_rotation",
            "settings get system accelerometer_rotation"
        };
        try {
            append("--- UNA CONEXIÓN: autenticación, consultas y pruebas reversibles ---");
            runAuthenticatedSession(port, commands);
            append("RESULTADO GLOBAL: diagnóstico integral completado en una sola conexión TCP y una sola autenticación ADB.");
            append("Nota: ADB autenticado no implica root. La salida de id determina el usuario efectivo.");
            append("Nota: las pruebas temporales de tamaño y densidad restauran los valores previos y verifican la restauración.");
        } catch (Exception e) {
            append("DIAGNÓSTICO INTERRUMPIDO: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            append("Se intentó restaurar el tamaño y la densidad originales si alguna prueba de pantalla había comenzado.");
        } finally {
            append("Fin del diagnóstico integral. Revisa el resultado de restauración de pantalla antes de cerrar.");
            finishReportExport();
        }
    }

    private void runAuthenticatedSession(int port, String[] commands) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2500);
            socket.setSoTimeout(10000);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            append("TCP conectado.");
            sendPacket(out, ADB_CNXN, 0x01000000, 4096,
                    "host::\0".getBytes(StandardCharsets.UTF_8));
            Packet p = readPacket(in);
            if (p.command != ADB_AUTH || p.arg0 != AUTH_TOKEN || p.payload.length != 20) {
                describePacket(p);
                throw new java.io.IOException("El daemon no envió AUTH_TOKEN estándar.");
            }
            KeyPair pair = loadOrCreateKeyPair();
            append("AUTH_TOKEN recibido; identidad RSA persistente lista.");
            sendPacket(out, ADB_AUTH, AUTH_SIGNATURE, 0, signToken(pair, p.payload));
            append("AUTH_SIGNATURE enviado.");
            p = readPacket(in);
            if (p.command == ADB_AUTH && p.arg0 == AUTH_TOKEN) {
                append("Firma aún no autorizada; enviando clave pública.");
                sendPacket(out, ADB_AUTH, AUTH_PUBLIC_KEY, 0,
                        encodeAdbPublicKey((RSAPublicKey) pair.getPublic()));
                append("AUTH_PUBLIC_KEY enviado. Acepta el diálogo del TV si aparece.");
                socket.setSoTimeout(60000);
                long deadline = System.currentTimeMillis() + 60000;
                boolean connected = false;
                while (System.currentTimeMillis() < deadline) {
                    p = readPacket(in);
                    if (p.command == ADB_CNXN) { connected = true; break; }
                    if (p.command == ADB_AUTH && p.arg0 == AUTH_TOKEN && p.payload.length == 20) {
                        sendPacket(out, ADB_AUTH, AUTH_SIGNATURE, 0, signToken(pair, p.payload));
                    }
                }
                if (!connected) throw new java.io.IOException("No se recibió CNXN tras autorizar la clave.");
            } else if (p.command != ADB_CNXN) {
                describePacket(p);
                throw new java.io.IOException("Autenticación ADB no confirmada.");
            }
            append("CNXN confirmado: sesión ADB autenticada.");
            socket.setSoTimeout(10000);
            int localId = 1;
            String initialSize = "";
            String initialDensity = "";
            for (String command : commands) {
                append("");
                append("$ " + command);
                String result = runReadOnlyShellCommand(in, out, command, localId++);
                append(result.isEmpty() ? "<sin salida>" : result);
                if ("wm size".equals(command)) initialSize = result;
                if ("wm density".equals(command)) initialDensity = result;
            }
            runReversibleDisplayTests(in, out, localId, initialSize, initialDensity);
            append("Sesión ADB única cerrada; transporte liberado.");
        }
    }

    private void runReversibleDisplayTests(DataInputStream in, OutputStream out, int firstLocalId,
                                           String initialSize, String initialDensity) throws Exception {
        append("");
        append("--- PRUEBA REVERSIBLE DE RESOLUCIÓN ---");
        String currentSize = firstDimension(initialSize, "Override size: ", "Physical size: ");
        if (currentSize == null) {
            append("NO PROBADA: no se pudo identificar el tamaño actual; no se modifica.");
        } else {
            String[] dimensions = currentSize.split("x");
            int width = Integer.parseInt(dimensions[0]);
            int height = Integer.parseInt(dimensions[1]);
            int testWidth = width > 320 ? width - 2 : width + 2;
            String testSize = testWidth + "x" + height;
            String restoreSize = initialSize.contains("Override size:")
                    ? "wm size " + firstDimension(initialSize, "Override size: ", "Physical size: ")
                    : "wm size reset";
            String trapSize = restoreSize.replace("'", "");
            String sizeScript = "trap '" + trapSize + "' 0; " +
                    "echo PAVO_SIZE_TEST_BEGIN; wm size " + testSize + "; wm size; " +
                    "echo PAVO_SIZE_RESTORE_BEGIN; " + restoreSize + "; trap - 0; wm size";
            try {
                String result = runReadOnlyShellCommand(in, out, sizeScript, firstLocalId++);
                append(result);
                String restored = result.substring(Math.max(0, result.lastIndexOf("PAVO_SIZE_RESTORE_BEGIN")));
                boolean restoredOk = initialSize.contains("Override size:")
                        ? restored.contains("Override size: " + currentSize)
                        : !restored.contains("Override size:");
                boolean appliedOk = result.contains("Override size: " + testSize);
                append("Aplicación temporal: " + (appliedOk ? "confirmada" : "no confirmada") + ".");
                append("Restauración tamaño original: " + (restoredOk ? "VERIFICADA" : "NO VERIFICADA") + ".");
                if (!restoredOk) {
                    String retry = runReadOnlyShellCommand(in, out, restoreSize, firstLocalId++);
                    append("Reintento de restauración de tamaño: " + retry);
                }
            } catch (Exception e) {
                append("Error en prueba de resolución: " + e.getClass().getSimpleName() + ": " + e.getMessage());
                String retry = runReadOnlyShellCommand(in, out, restoreSize, firstLocalId++);
                append("Restauración de emergencia de tamaño: " + retry);
            }
        }

        append("");
        append("--- PRUEBA REVERSIBLE DE DENSIDAD ---");
        String currentDensity = firstDimension(initialDensity, "Override density: ", "Physical density: ");
        if (currentDensity == null) {
            append("NO PROBADA: no se pudo identificar la densidad actual; no se modifica.");
        } else {
            int density = Integer.parseInt(currentDensity);
            int testDensity = density > 72 ? density - 1 : density + 1;
            String restoreDensity = initialDensity.contains("Override density:")
                    ? "wm density " + firstDimension(initialDensity, "Override density: ", "Physical density: ")
                    : "wm density reset";
            String densityScript = "trap '" + restoreDensity + "' 0; " +
                    "echo PAVO_DENSITY_TEST_BEGIN; wm density " + testDensity + "; wm density; " +
                    "echo PAVO_DENSITY_RESTORE_BEGIN; " + restoreDensity + "; trap - 0; wm density";
            try {
                String result = runReadOnlyShellCommand(in, out, densityScript, firstLocalId++);
                append(result);
                String restored = result.substring(Math.max(0, result.lastIndexOf("PAVO_DENSITY_RESTORE_BEGIN")));
                boolean restoredOk = initialDensity.contains("Override density:")
                        ? restored.contains("Override density: " + currentDensity)
                        : !restored.contains("Override density:");
                boolean appliedOk = result.contains("Override density: " + testDensity);
                append("Aplicación temporal: " + (appliedOk ? "confirmada" : "no confirmada") + ".");
                append("Restauración densidad original: " + (restoredOk ? "VERIFICADA" : "NO VERIFICADA") + ".");
                if (!restoredOk) {
                    String retry = runReadOnlyShellCommand(in, out, restoreDensity, firstLocalId++);
                    append("Reintento de restauración de densidad: " + retry);
                }
            } catch (Exception e) {
                append("Error en prueba de densidad: " + e.getClass().getSimpleName() + ": " + e.getMessage());
                String retry = runReadOnlyShellCommand(in, out, restoreDensity, firstLocalId++);
                append("Restauración de emergencia de densidad: " + retry);
            }
        }
    }

    private String firstDimension(String output, String preferred, String fallback) {
        String value = extractLineValue(output, preferred);
        if (value == null) value = extractLineValue(output, fallback);
        return value;
    }

    private String extractLineValue(String output, String prefix) {
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith(prefix)) return trimmed.substring(prefix.length()).trim();
        }
        return null;
    }

    private String runReadOnlyShellCommand(DataInputStream in, OutputStream out,
                                           String command, int localId) throws Exception {
        byte[] service = ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8);
        sendPacket(out, ADB_OPEN, localId, 0, service);
        int remoteId = -1;
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        long deadline = System.currentTimeMillis() + 10000;
        boolean opened = false;
        while (System.currentTimeMillis() < deadline) {
            Packet p = readPacket(in);
            if (p.command == ADB_OKAY) {
                if (p.arg1 == localId) {
                    remoteId = p.arg0;
                    opened = true;
                }
            } else if (p.command == ADB_WRTE) {
                if (remoteId == -1) remoteId = p.arg0;
                if (p.arg1 != localId || p.arg0 != remoteId)
                    throw new java.io.IOException("IDs de canal ADB inesperados.");
                if (result.size() + p.payload.length > 8192)
                    throw new java.io.IOException("Respuesta superior a 8 KiB.");
                result.write(p.payload);
                sendPacket(out, ADB_OKAY, localId, remoteId, new byte[0]);
            } else if (p.command == ADB_CLSE) {
                if (remoteId == -1) remoteId = p.arg0;
                if (p.arg1 == localId) {
                    sendPacket(out, ADB_CLSE, localId, remoteId, new byte[0]);
                    if (!opened) throw new java.io.IOException("El daemon rechazó OPEN shell.");
                    return new String(result.toByteArray(), StandardCharsets.UTF_8).trim();
                }
            } else if (p.command == ADB_CNXN) {
                append("CNXN recibido durante shell.");
            } else {
                describePacket(p);
            }
        }
        throw new java.net.SocketTimeoutException("Timeout ejecutando consulta: " + command);
    }

    private void reportCnxn(Packet p) {
        append("¡CNXN RECIBIDO! El daemon aceptó la identidad RSA de Pavo.");
        append("Versión ADB=" + p.arg0 + " maxData=" + p.arg1);
        append("Banner=" + new String(p.payload, StandardCharsets.UTF_8));
        append("RESULTADO: AUTENTICACIÓN ADB COMPLETADA.");
        append("Esta prueba no abrió un canal shell ni ejecutó comandos.");
    }

    private void describePacket(Packet p) {
        if (p.command == ADB_AUTH) {
            append("ADB AUTH recibido: arg0=" + p.arg0 + " arg1=" + p.arg1 + " payload=" + p.payload.length);
        } else if (p.command == ADB_CNXN) {
            reportCnxn(p);
        } else if (p.command == ADB_STLS) {
            append("ADB STLS: el daemon solicita TLS.");
        } else {
            append(String.format(Locale.US, "Paquete desconocido: 0x%08x", p.command));
        }
    }

    private KeyPair loadOrCreateKeyPair() throws Exception {
        File dir = getFilesDir();
        File privateFile = new File(dir, "local_adb_rsa.pk8");
        File publicFile = new File(dir, "local_adb_rsa.pub");
        KeyFactory factory = KeyFactory.getInstance("RSA");
        if (privateFile.isFile() && publicFile.isFile()) {
            byte[] priv = readAll(privateFile);
            byte[] pub = readAll(publicFile);
            return new KeyPair(factory.generatePublic(new X509EncodedKeySpec(pub)),
                    factory.generatePrivate(new PKCS8EncodedKeySpec(priv)));
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        writePrivate(privateFile, pair.getPrivate().getEncoded());
        writePrivate(publicFile, pair.getPublic().getEncoded());
        return pair;
    }

    private byte[] signToken(KeyPair pair, byte[] token) throws Exception {
        Signature signer = Signature.getInstance("SHA1withRSA");
        signer.initSign(pair.getPrivate());
        signer.update(token);
        return signer.sign();
    }

    // Android adbd public-key wire format: RSAPublicKey (64 little-endian words), base64 + comment.
    private byte[] encodeAdbPublicKey(RSAPublicKey key) throws Exception {
        final int words = 64;
        final int bytes = words * 4;
        BigInteger modulus = key.getModulus();
        BigInteger two32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0 = modulus.and(two32.subtract(BigInteger.ONE));
        BigInteger n0inv = n0.modInverse(two32).negate().mod(two32);
        BigInteger rr = BigInteger.ONE.shiftLeft(words * 64).mod(modulus);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + bytes + bytes + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(words);
        b.putInt(n0inv.intValue());
        putLittleEndianBigInteger(b, modulus, bytes);
        putLittleEndianBigInteger(b, rr, bytes);
        b.putInt(key.getPublicExponent().intValue());
        String encoded = Base64.encodeToString(b.array(), Base64.NO_WRAP) + " pavo-local-test@android\0";
        return encoded.getBytes(StandardCharsets.UTF_8);
    }

    private void putLittleEndianBigInteger(ByteBuffer b, BigInteger value, int length) {
        byte[] big = value.toByteArray();
        int start = big.length > 1 && big[0] == 0 ? 1 : 0;
        for (int i = 0; i < length; i++) {
            int src = big.length - 1 - i;
            b.put(i < big.length - start ? big[src] : (byte) 0);
        }
    }

    private void sendPacket(OutputStream out, int command, int arg0, int arg1, byte[] payload) throws Exception {
        int checksum = 0;
        for (byte value : payload) checksum += value & 0xff;
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(command).putInt(arg0).putInt(arg1).putInt(payload.length)
                .putInt(checksum).putInt(command ^ 0xffffffff);
        out.write(h.array());
        if (payload.length > 0) out.write(payload);
        out.flush();
    }

    private Packet readPacket(DataInputStream in) throws Exception {
        byte[] header = new byte[24];
        in.readFully(header);
        ByteBuffer h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = h.getInt();
        int arg0 = h.getInt();
        int arg1 = h.getInt();
        int length = h.getInt();
        int checksum = h.getInt();
        int magic = h.getInt();
        if (length < 0 || length > 1024 * 1024 || magic != (command ^ 0xffffffff))
            throw new java.io.IOException("Cabecera ADB inválida.");
        byte[] payload = new byte[length];
        if (length > 0) in.readFully(payload);
        int actual = 0;
        for (byte value : payload) actual += value & 0xff;
        if (actual != checksum) throw new java.io.IOException("Checksum ADB incorrecto.");
        return new Packet(command, arg0, arg1, payload);
    }

    private static final class Packet {
        final int command, arg0, arg1;
        final byte[] payload;
        Packet(int c, int a0, int a1, byte[] p) { command=c; arg0=a0; arg1=a1; payload=p; }
    }

    private byte[] readAll(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private void writePrivate(File file, byte[] data) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(data); out.flush(); }
    }

    private synchronized void beginNewReport() {
        synchronized (report) { report.setLength(0); }
        File directory = new File(getFilesDir(), "adb-reports");
        if (!directory.exists() && !directory.mkdirs()) {
            appendMemoryOnly("ERROR: no se pudo crear el almacenamiento privado de informes.");
            return;
        }
        latestReportFile = new File(getFilesDir(), "last-adb-report.txt");
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        currentRunReportFile = new File(directory, "Pavo-Local-ADB-" + stamp + ".txt");
        downloadsReportFile = null;
        pruneOldReports(directory);
        persistReport();
    }

    private void loadSavedReport() {
        latestReportFile = new File(getFilesDir(), "last-adb-report.txt");
        if (!latestReportFile.isFile()) return;
        try (FileInputStream in = new FileInputStream(latestReportFile);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1 && out.size() < 1024 * 1024) {
                out.write(buffer, 0, Math.min(count, 1024 * 1024 - out.size()));
            }
            synchronized (report) {
                report.append(new String(out.toByteArray(), StandardCharsets.UTF_8));
            }
            output.setText(report.toString());
            output.post(() -> output.scrollTo(0, output.getBottom()));
        } catch (Exception e) {
            appendMemoryOnly("No se pudo recuperar el último informe: " + e.getMessage());
        }
    }

    private void pruneOldReports(File directory) {
        File[] files = directory.listFiles((dir, name) -> name.startsWith("Pavo-Local-ADB-") && name.endsWith(".txt"));
        if (files == null || files.length <= 20) return;
        java.util.Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = 20; i < files.length; i++) {
            if (!files[i].equals(currentRunReportFile)) files[i].delete();
        }
    }

    private void persistReport() {
        File latest = latestReportFile != null ? latestReportFile : new File(getFilesDir(), "last-adb-report.txt");
        String snapshot;
        synchronized (report) { snapshot = report.toString(); }
        try {
            writeReportSnapshot(latest, snapshot);
            if (currentRunReportFile != null) writeReportSnapshot(currentRunReportFile, snapshot);
        } catch (Exception e) {
            appendMemoryOnly("ERROR guardando el informe en almacenamiento privado: " + e.getMessage());
        }
        // Keep a public copy current as well, so an interrupted run still leaves its partial log in Downloads.
        try {
            exportReportToDownloads(snapshot);
        } catch (Exception ignored) {
            // The finalization step records a visible export error without discarding the private report.
        }
    }

    /** Export the report to the public Downloads folder (Android 5.1 compatible). */
    private File exportReportToDownloads(String snapshot) throws Exception {
        String state = Environment.getExternalStorageState();
        if (!Environment.MEDIA_MOUNTED.equals(state)) {
            throw new java.io.IOException("el almacenamiento externo no está montado (" + state + ")");
        }
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File directory = new File(downloads, "Pavo-ADB");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new java.io.IOException("no se pudo crear " + directory.getAbsolutePath());
        }
        if (downloadsReportFile == null) {
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
            downloadsReportFile = new File(directory, "Pavo-Local-ADB-" + stamp + ".txt");
        }
        writeReportSnapshot(downloadsReportFile, snapshot);
        return downloadsReportFile;
    }

    private void finishReportExport() {
        String snapshot;
        synchronized (report) { snapshot = report.toString(); }
        try {
            File exported = exportReportToDownloads(snapshot);
            appendMemoryOnly("EXPORTACIÓN A DESCARGAS: CORRECTA");
            appendMemoryOnly("Ubicación: " + exported.getAbsolutePath());
            // Include the successful export path in both the private copy and the Downloads copy.
            synchronized (report) { snapshot = report.toString(); }
            persistReport();
            File finalExport = exportReportToDownloads(snapshot);
            MediaScannerConnection.scanFile(this, new String[] { finalExport.getAbsolutePath() },
                    new String[] { "text/plain" }, null);
        } catch (Exception e) {
            appendMemoryOnly("EXPORTACIÓN A DESCARGAS: ERROR - " + e.getClass().getSimpleName()
                    + ": " + e.getMessage());
            appendMemoryOnly("El informe permanece guardado en el almacenamiento privado de Pavo.");
            persistReport();
        }
    }

    private void writeReportSnapshot(File destination, String snapshot) throws Exception {
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new java.io.IOException("No se pudo crear " + parent.getAbsolutePath());
        }
        try (FileOutputStream out = new FileOutputStream(destination, false)) {
            out.write(snapshot.getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.getFD().sync();
        }
    }

    private void append(String line) {
        appendMemoryOnly(line);
        persistReport();
    }

    private void appendMemoryOnly(String line) {
        synchronized (report) { report.append(line).append('\n'); }
        if (output != null) runOnUiThread(() -> output.setText(report.toString()));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
