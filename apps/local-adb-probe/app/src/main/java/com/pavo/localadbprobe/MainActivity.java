package com.pavo.localadbprobe;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int ADB_CNXN = 0x4e584e43;
    private static final int ADB_AUTH = 0x48545541;
    private static final int ADB_STLS = 0x534c5453;
    private static final int[] CANDIDATE_PORTS = {5555, 5556, 5557, 5558, 5037, 37099};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final StringBuilder report = new StringBuilder();
    private TextView output;
    private EditText portInput;
    private Button scanButton;
    private Button testButton;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        append("PAVO LOCAL ADB TEST 1.0");
        append("Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        append("ABI: " + (Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "desconocida"));
        append("Destino fijo: 127.0.0.1 (este mismo TV)");
        append("");
        append("Esta prueba NO activa ADB, NO cambia propiedades y NO ejecuta comandos shell.");
        append("Solo comprueba puertos locales y envía el saludo inicial del protocolo ADB.");
    }

    private void buildUi() {
        int pad = dp(18);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setFocusableInTouchMode(true);

        TextView title = new TextView(this);
        title.setText("Pavo · Diagnóstico ADB local");
        title.setTextSize(24);
        title.setTextColor(0xff80cbc4);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Comprueba si el propio Android TV acepta ADB en loopback.");
        subtitle.setTextSize(16);
        subtitle.setPadding(0, dp(6), 0, dp(14));
        root.addView(subtitle);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        portInput = new EditText(this);
        portInput.setSingleLine(true);
        portInput.setText("5555");
        portInput.setTextSize(18);
        portInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        portInput.setHint("Puerto");
        row.addView(portInput, new LinearLayout.LayoutParams(dp(130), dp(54)));

        testButton = new Button(this);
        testButton.setText("Probar puerto");
        row.addView(testButton, new LinearLayout.LayoutParams(-2, dp(54)));
        root.addView(row);

        scanButton = new Button(this);
        scanButton.setText("Buscar puertos ADB locales");
        root.addView(scanButton, new LinearLayout.LayoutParams(-1, dp(54)));

        Button copyButton = new Button(this);
        copyButton.setText("Copiar informe");
        root.addView(copyButton, new LinearLayout.LayoutParams(-1, dp(48)));

        ScrollView scroll = new ScrollView(this);
        output = new TextView(this);
        output.setTextSize(14);
        output.setTextColor(0xffeeeeee);
        output.setTypeface(android.graphics.Typeface.MONOSPACE);
        output.setTextIsSelectable(true);
        output.setPadding(dp(10), dp(10), dp(10), dp(10));
        output.setBackgroundColor(0xff202124);
        scroll.addView(output);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        testButton.setOnClickListener(v -> {
            int port;
            try { port = Integer.parseInt(portInput.getText().toString().trim()); }
            catch (Exception e) { append("Puerto inválido."); return; }
            if (port < 1 || port > 65535) { append("El puerto debe estar entre 1 y 65535."); return; }
            runAsync(() -> probeAndReport(port));
        });
        scanButton.setOnClickListener(v -> runAsync(() -> {
            append("=== BÚSQUEDA LOCAL ===");
            for (int port : CANDIDATE_PORTS) probeAndReport(port);
            append("=== FIN DE BÚSQUEDA ===");
        }));
        copyButton.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Pavo ADB local report", report.toString()));
            append("Informe copiado al portapapeles.");
        });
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
            scanButton.setEnabled(!busy);
            testButton.setEnabled(!busy);
        });
    }

    private void probeAndReport(int port) {
        append("");
        append("--- 127.0.0.1:" + port + " ---");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 700);
            socket.setSoTimeout(1400);
            append("TCP: ABIERTO");
            byte[] greeting = makeCnxn();
            OutputStream out = socket.getOutputStream();
            out.write(greeting);
            out.flush();

            DataInputStream in = new DataInputStream(socket.getInputStream());
            byte[] header = new byte[24];
            in.readFully(header);
            ByteBuffer h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
            int command = h.getInt();
            int arg0 = h.getInt();
            int arg1 = h.getInt();
            int length = h.getInt();
            int checksum = h.getInt();
            int magic = h.getInt();

            if (length < 0 || length > 1024 * 1024 || magic != (command ^ 0xffffffff)) {
                append("Protocolo: respuesta no reconocida (no confirma ADB).");
                return;
            }
            byte[] payload = new byte[length];
            if (length > 0) in.readFully(payload);

            if (command == ADB_AUTH) {
                append("ADB: DETECTADO · AUTH requerido");
                append("El daemon respondió al saludo ADB y solicita autenticación RSA.");
                append("arg0=" + arg0 + " arg1=" + arg1 + " checksum=" + checksum);
            } else if (command == ADB_CNXN) {
                append("ADB: DETECTADO · CNXN");
                append("El daemon aceptó el saludo inicial. No se ejecutó ningún shell.");
                append("Versión=" + arg0 + " maxData=" + arg1);
                append("Banner=" + new String(payload, StandardCharsets.UTF_8));
            } else if (command == ADB_STLS) {
                append("ADB: DETECTADO · STLS (solicita TLS)");
                append("Este APK de diagnóstico no continúa el intercambio TLS.");
            } else {
                append(String.format(Locale.US, "TCP abierto; respuesta ADB desconocida: 0x%08x", command));
            }
        } catch (java.net.ConnectException e) {
            append("TCP: CERRADO / conexión rechazada.");
        } catch (java.net.SocketTimeoutException e) {
            append("TCP abierto, pero sin respuesta ADB válida dentro del tiempo límite.");
            append("Puede ser otro servicio o un daemon que no respondió al saludo.");
        } catch (java.io.EOFException e) {
            append("El puerto aceptó TCP, pero cerró antes de responder al protocolo ADB.");
        } catch (Exception e) {
            append("Error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private byte[] makeCnxn() {
        byte[] payload = "host::\0".getBytes(StandardCharsets.UTF_8);
        int checksum = 0;
        for (byte b : payload) checksum += (b & 0xff);
        ByteBuffer packet = ByteBuffer.allocate(24 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        packet.putInt(ADB_CNXN);
        packet.putInt(0x01000000);
        packet.putInt(4096);
        packet.putInt(payload.length);
        packet.putInt(checksum);
        packet.putInt(ADB_CNXN ^ 0xffffffff);
        packet.put(payload);
        return packet.array();
    }

    private void append(String line) {
        synchronized (report) { report.append(line).append('\n'); }
        runOnUiThread(() -> {
            output.setText(report.toString());
        });
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
