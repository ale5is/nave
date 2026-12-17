package com.pavo.localadbprobe;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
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
    private static final int REQ_STORAGE = 41;
    private static final int[] CANDIDATE_PORTS = {5555, 5556, 5557, 5558};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final StringBuilder report = new StringBuilder();
    private TextView output;
    private EditText portInput;
    private Button authButton;
    private Button scanButton;
    private Button shellTestButton;
    private File logFile;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        append("PAVO LOCAL ADB AUTH TEST 2.0");
        append("Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        append("Destino: 127.0.0.1 (este mismo TV)");
        append("La prueba usa una identidad RSA propia guardada en el almacenamiento privado de esta app.");
        append("No ejecuta comandos shell, no cambia propiedades y no reinicia adbd.");
        ensureLogFile();
        persistReport();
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
        subtitle.setText("Prueba la autenticación RSA con el ADB del propio televisor.");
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
        authButton.setText("Autenticar ADB local");
        root.addView(authButton, new LinearLayout.LayoutParams(-1, dp(56)));

        shellTestButton = new Button(this);
        shellTestButton.setText("Consultar modelo por ADB");
        root.addView(shellTestButton, new LinearLayout.LayoutParams(-1, dp(56)));

        scanButton = new Button(this);
        scanButton.setText("Buscar puertos locales");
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
                if (!hasLogPermission()) {
                    requestLogPermission();
                    return;
                }
                runAsync(() -> authenticate(port));
            }
        });
        shellTestButton.setOnClickListener(v -> {
            int port = selectedPort();
            if (port > 0) {
                if (!hasLogPermission()) { requestLogPermission(); return; }
                runAsync(() -> testReadOnlyShell(port));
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

    private boolean hasLogPermission() {
        return Build.VERSION.SDK_INT < 23 ||
                checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLogPermission() {
        if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                ensureLogFile();
                append("Permiso concedido. El informe se guardará en Descargas.");
                append("Pulsa otra vez «Autenticar ADB local» para iniciar la prueba.");
            } else {
                append("Permiso de almacenamiento denegado. La prueba RSA no se inicia porque solicitaste guardar el log en Descargas.");
            }
        }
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

    private void authenticate(int port) {
        append("");
        append("=== AUTENTICACIÓN ADB RSA ===");
        append("Conectando a 127.0.0.1:" + port);
        if (!hasLogPermission()) {
            append("Falta permiso para escribir el informe en Descargas.");
            return;
        }
        ensureLogFile();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1500);
            socket.setSoTimeout(2500);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            append("TCP conectado.");
            sendPacket(out, ADB_CNXN, 0x01000000, 4096, "host::\0".getBytes(StandardCharsets.UTF_8));

            Packet first = readPacket(in);
            if (first.command != ADB_AUTH || first.arg0 != AUTH_TOKEN || first.payload.length != 20) {
                describePacket(first);
                append("El daemon no envió un desafío AUTH_TOKEN estándar; se detiene sin enviar credenciales.");
                return;
            }
            append("AUTH_TOKEN recibido (20 bytes).");
            KeyPair pair = loadOrCreateKeyPair();
            append("Identidad RSA de Pavo lista (2048 bits, persistente en datos privados de la app).");

            byte[] signature = signToken(pair, first.payload);
            sendPacket(out, ADB_AUTH, AUTH_SIGNATURE, 0, signature);
            append("AUTH_SIGNATURE enviado.");

            Packet response = readPacket(in);
            if (response.command == ADB_CNXN) {
                reportCnxn(response);
                return;
            }
            if (response.command != ADB_AUTH || response.arg0 != AUTH_TOKEN) {
                describePacket(response);
                append("Respuesta inesperada después de la firma.");
                return;
            }

            append("El daemon no aceptó la firma inicial; enviando clave pública ADB para autorización.");
            byte[] publicKey = encodeAdbPublicKey((RSAPublicKey) pair.getPublic());
            sendPacket(out, ADB_AUTH, AUTH_PUBLIC_KEY, 0, publicKey);
            append("AUTH_PUBLIC_KEY enviado.");
            append("Si aparece un diálogo de autorización ADB en el TV, acepta la clave de Pavo.");
            append("Esperando respuesta del daemon hasta 30 segundos...");
            socket.setSoTimeout(30000);

            long deadline = System.currentTimeMillis() + 30000;
            while (System.currentTimeMillis() < deadline) {
                try {
                    Packet p = readPacket(in);
                    if (p.command == ADB_CNXN) {
                        reportCnxn(p);
                        return;
                    }
                    if (p.command == ADB_AUTH) {
                        append("El daemon volvió a solicitar autenticación (AUTH arg0=" + p.arg0 + ").");
                        if (p.arg0 == AUTH_TOKEN && p.payload.length == 20) {
                            sendPacket(out, ADB_AUTH, AUTH_SIGNATURE, 0, signToken(pair, p.payload));
                            append("Nuevo AUTH_SIGNATURE enviado.");
                        }
                        continue;
                    }
                    describePacket(p);
                    if (p.command == ADB_STLS) append("El daemon solicita TLS; esta prueba no implementa TLS.");
                } catch (java.net.SocketTimeoutException timeout) {
                    append("Tiempo de espera agotado; no se recibió CNXN.");
                    break;
                }
            }
            append("RESULTADO: ADB respondió, pero no se confirmó una sesión autenticada.");
            append("Revisa si Android mostró un diálogo de autorización y vuelve a ejecutar la prueba.");
        } catch (java.net.SocketTimeoutException e) {
            append("Timeout esperando respuesta ADB: " + e.getMessage());
        } catch (Exception e) {
            append("ERROR ADB: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            append("Fin de prueba. No se ejecutaron comandos shell.");
            persistReport();
        }
    }


    // Separate, explicitly read-only second-stage test. It executes exactly one fixed getprop.
    private void testReadOnlyShell(int port) {
        append("");
        append("=== PRUEBA ADB SHELL DE SOLO LECTURA ===");
        append("Único comando permitido: getprop ro.product.model");
        if (!hasLogPermission()) { append("Falta permiso para guardar el informe."); return; }
        ensureLogFile();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1500);
            socket.setSoTimeout(5000);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            append("Conectado a 127.0.0.1:" + port);
            sendPacket(out, ADB_CNXN, 0x01000000, 4096, "host::\\0".getBytes(StandardCharsets.UTF_8));
            Packet p = readPacket(in);
            if (p.command != ADB_AUTH || p.arg0 != AUTH_TOKEN || p.payload.length != 20) {
                describePacket(p);
                append("No se recibió AUTH_TOKEN esperado; no se abrió shell.");
                return;
            }
            KeyPair pair = loadOrCreateKeyPair();
            sendPacket(out, ADB_AUTH, AUTH_SIGNATURE, 0, signToken(pair, p.payload));
            append("AUTH_SIGNATURE enviado.");
            p = readPacket(in);
            if (p.command == ADB_AUTH && p.arg0 == AUTH_TOKEN) {
                sendPacket(out, ADB_AUTH, AUTH_PUBLIC_KEY, 0, encodeAdbPublicKey((RSAPublicKey) pair.getPublic()));
                append("AUTH_PUBLIC_KEY enviado; esperando autorización local.");
                socket.setSoTimeout(30000);
                long deadline = System.currentTimeMillis() + 30000;
                boolean connected = false;
                while (System.currentTimeMillis() < deadline) {
                    p = readPacket(in);
                    if (p.command == ADB_CNXN) { connected = true; break; }
                    if (p.command == ADB_AUTH && p.arg0 == AUTH_TOKEN && p.payload.length == 20) {
                        sendPacket(out, ADB_AUTH, AUTH_SIGNATURE, 0, signToken(pair, p.payload));
                    }
                }
                if (!connected) { append("No se autenticó ADB; no se abrió shell."); return; }
            } else if (p.command != ADB_CNXN) {
                describePacket(p);
                append("Autenticación no confirmada; no se abrió shell.");
                return;
            }
            append("CNXN confirmado; abriendo canal shell de solo lectura.");
            socket.setSoTimeout(8000);
            final int localId = 1;
            byte[] service = "shell:getprop ro.product.model\\0".getBytes(StandardCharsets.UTF_8);
            sendPacket(out, ADB_OPEN, localId, 0, service);
            int remoteId = -1;
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            long deadline = System.currentTimeMillis() + 8000;
            boolean closed = false;
            while (System.currentTimeMillis() < deadline && !closed) {
                p = readPacket(in);
                if (p.command == ADB_OKAY) {
                    if (remoteId == -1 && p.arg1 == localId) {
                        remoteId = p.arg0;
                        append("Canal shell abierto.");
                    }
                } else if (p.command == ADB_WRTE) {
                    if (remoteId == -1) remoteId = p.arg0;
                    if (p.arg1 != localId || p.arg0 != remoteId) throw new java.io.IOException("IDs ADB de canal inesperados.");
                    if (result.size() + p.payload.length > 4096) throw new java.io.IOException("Respuesta excede el límite de 4 KiB.");
                    result.write(p.payload);
                    sendPacket(out, ADB_OKAY, localId, remoteId, new byte[0]);
                } else if (p.command == ADB_CLSE) {
                    if (remoteId == -1) remoteId = p.arg0;
                    if (p.arg1 == localId) {
                        sendPacket(out, ADB_CLSE, localId, remoteId, new byte[0]);
                        closed = true;
                    }
                } else if (p.command == ADB_CNXN) {
                    append("CNXN adicional recibido.");
                } else {
                    describePacket(p);
                }
            }
            String model = new String(result.toByteArray(), StandardCharsets.UTF_8).trim();
            append("Respuesta getprop: " + (model.isEmpty() ? "<vacía>" : model));
            if ("QM152E".equals(model)) append("RESULTADO: SHELL ADB CONFIRMADO; modelo QM152E verificado.");
            else append("RESULTADO: canal shell respondió, pero el modelo no coincide o la respuesta está vacía.");
            append("Canal cerrado. No se ejecutaron operaciones de escritura.");
        } catch (java.net.SocketTimeoutException e) {
            append("Timeout en la prueba shell: " + e.getMessage());
        } catch (Exception e) {
            append("ERROR en prueba shell: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            append("Fin de prueba de solo lectura.");
            persistReport();
        }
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
        ByteBuffer b = ByteBuffer.allocate(4 + bytes + 4 + bytes + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(words);
        putLittleEndianBigInteger(b, modulus, bytes);
        b.putInt(n0inv.intValue());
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

    private synchronized void ensureLogFile() {
        if (logFile != null) return;
        try {
            File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!downloads.exists() && !downloads.mkdirs()) {
                appendMemoryOnly("No se pudo crear Descargas: " + downloads.getAbsolutePath());
                return;
            }
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
            logFile = new File(downloads, "Pavo-Local-ADB-" + stamp + ".txt");
            try (FileOutputStream out = new FileOutputStream(logFile, true)) {
                out.write(("Pavo Local ADB Auth Test 2.0\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            appendMemoryOnly("No se pudo preparar log en Descargas: " + e.getMessage());
        }
    }

    private void persistReport() {
        if (!hasLogPermission()) return;
        if (logFile == null) ensureLogFile();
        if (logFile == null) return;
        try (FileOutputStream out = new FileOutputStream(logFile, false)) {
            synchronized (report) { out.write(report.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception e) {
            appendMemoryOnly("Error guardando log: " + e.getMessage());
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
