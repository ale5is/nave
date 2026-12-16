package com.pavo.gamebooster;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Built-in pairing and connection flow for Android Wireless debugging. */
public class AdbSetupActivity extends Activity {
    private EditText pairingPort;
    private EditText pairingCode;
    private EditText sessionPort;
    private TextView status;
    private Button pairButton;
    private Button connectButton;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!AdbCompat.isSupported()) {
            finish();
            return;
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(22, 22, 22, 22);
        content.setBackgroundColor(0xFF101827);

        TextView title = text("ADB INTEGRADO · SIN APP EXTRA", 22, 0xFFFFFFFF);
        content.addView(title);
        TextView description = text(
                "Pavo se conecta directamente al servicio ADB de Android como UID shell (2000). "
                + "No necesitas instalar Shizuku. Solo debes emparejar Pavo una vez y volver a conectar "
                + "cuando Android cambie el puerto de Depuración inalámbrica.", 14, 0xFFB9C9DD);
        description.setPadding(0, 10, 0, 16);
        content.addView(description);

        Button openSettings = new Button(this);
        openSettings.setText("ABRIR OPCIONES DE DESARROLLADOR");
        openSettings.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
            catch (Exception error) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        });
        content.addView(openSettings);

        TextView steps = text(
                "1. Activa Depuración inalámbrica.\n"
                + "2. Entra en ‘Emparejar dispositivo con código’ y deja esa pantalla abierta.\n"
                + "3. Copia el puerto de emparejamiento y el código de seis dígitos aquí.\n"
                + "4. Después del emparejamiento, vuelve a la pantalla principal de Depuración inalámbrica "
                + "y copia su puerto de conexión (es distinto del puerto de emparejamiento).",
                14, 0xFFEAF2FF);
        steps.setPadding(0, 16, 0, 12);
        content.addView(steps);

        pairingPort = field("Puerto de emparejamiento", InputType.TYPE_CLASS_NUMBER);
        pairingCode = field("Código de seis dígitos", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pairingCode.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});
        content.addView(pairingPort);
        content.addView(pairingCode);

        pairButton = new Button(this);
        pairButton.setText("EMPAREJAR PAVO CON ANDROID");
        pairButton.setOnClickListener(v -> pair());
        content.addView(pairButton);

        TextView sessionLabel = text(
                "Una vez emparejado, copia el puerto que aparece en la pantalla principal de Depuración inalámbrica:",
                14, 0xFFB9C9DD);
        sessionLabel.setPadding(0, 18, 0, 4);
        content.addView(sessionLabel);
        sessionPort = field("Puerto de conexión ADB", InputType.TYPE_CLASS_NUMBER);
        content.addView(sessionPort);

        connectButton = new Button(this);
        connectButton.setText("CONECTAR ADB · UID 2000");
        connectButton.setOnClickListener(v -> connect());
        content.addView(connectButton);

        status = text("Estado: " + (AdbCompat.isPaired(this)
                ? "Pavo ya está emparejado; puedes volver a conectar."
                : "Aún no hay una identidad emparejada."), 14, 0xFFFFD18A);
        status.setPadding(0, 16, 0, 16);
        content.addView(status);

        Button back = new Button(this);
        back.setText("VOLVER A PAVO");
        back.setOnClickListener(v -> finish());
        content.addView(back);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);
    }

    private void pair() {
        final int port;
        try { port = Integer.parseInt(pairingPort.getText().toString().trim()); }
        catch (Exception error) { status.setText("Introduce el puerto de emparejamiento que muestra Android."); return; }
        String code = pairingCode.getText().toString().trim();
        setBusy(true, "Emparejando con el servicio ADB de Android…");
        new Thread(() -> {
            String error = AdbCompat.pair(this, port, code);
            runOnUiThread(() -> {
                setBusy(false, error == null
                        ? "Emparejamiento correcto. Vuelve a la pantalla principal de Depuración inalámbrica y copia el puerto de conexión."
                        : "No se pudo emparejar: " + error);
                if (error == null) sessionPort.requestFocus();
            });
        }, "PavoAdbPairing").start();
    }

    private void connect() {
        final int port;
        try { port = Integer.parseInt(sessionPort.getText().toString().trim()); }
        catch (Exception error) { status.setText("Introduce el puerto de conexión de Depuración inalámbrica."); return; }
        setBusy(true, "Conectando y verificando UID shell 2000…");
        new Thread(() -> {
            String error = AdbCompat.connect(this, port);
            runOnUiThread(() -> {
                setBusy(false, error == null
                        ? "Conectado. Pavo ejecutará los comandos permitidos como UID shell 2000, sin Root."
                        : "No se pudo conectar: " + error);
                if (error == null) {
                    setResult(RESULT_OK);
                    new android.os.Handler().postDelayed(this::finish, 900);
                }
            });
        }, "PavoAdbConnect").start();
    }

    private void setBusy(boolean busy, String message) {
        pairButton.setEnabled(!busy);
        connectButton.setEnabled(!busy);
        status.setText(message);
    }

    private EditText field(String hint, int inputType) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(hint);
        input.setInputType(inputType);
        input.setTextColor(0xFFFFFFFF);
        input.setHintTextColor(0xFF8FA4BE);
        return input;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    @Override protected void onResume() {
        super.onResume();
        if (status != null && AdbCompat.isConnected()) {
            status.setText("Conectado a ADB como UID shell 2000.");
        }
    }
}
