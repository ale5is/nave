package com.pavo.gamebooster;

import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Build;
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

        Button notificationPairing = new Button(this);
        notificationPairing.setText("INICIAR EMPAREJAMIENTO AUTOMÁTICO");
        notificationPairing.setOnClickListener(v -> requestNotificationsAndStartPairing());
        content.addView(notificationPairing);

        Button openSettings = new Button(this);
        openSettings.setText("ABRIR OPCIONES DE DESARROLLADOR");
        openSettings.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
            catch (Exception error) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        });
        content.addView(openSettings);

        TextView steps = text(
                "1. Pulsa ‘Iniciar emparejamiento automático’; Pavo crea la notificación y abre Opciones de desarrollador.\n"
                + "2. Activa Depuración inalámbrica y entra en ‘Emparejar dispositivo con código’.\n"
                + "3. Desliza el panel de notificaciones y escribe el código de seis dígitos en la notificación de Pavo, igual que en Shizuku.\n"
                + "4. Pavo detecta automáticamente ambos puertos, guarda su identidad y conecta. No necesitas copiar puertos ni activar Accesibilidad para emparejar.",
                14, 0xFFEAF2FF);
        steps.setPadding(0, 16, 0, 12);
        content.addView(steps);

        TextView manualTitle = text("ALTERNATIVA MANUAL · SI NO APARECE LA NOTIFICACIÓN", 13, 0xFFFFD18A);
        manualTitle.setPadding(0, 16, 0, 4);
        content.addView(manualTitle);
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

        Button manualToggle = new Button(this);
        manualToggle.setText("MOSTRAR EMPAREJAMIENTO MANUAL");
        content.addView(manualToggle);
        View[] manualViews = {manualTitle, pairingPort, pairingCode, pairButton, sessionLabel, sessionPort, connectButton};
        for (View view : manualViews) view.setVisibility(View.GONE);
        manualToggle.setOnClickListener(v -> {
            boolean show = pairingPort.getVisibility() != View.VISIBLE;
            for (View view : manualViews) view.setVisibility(show ? View.VISIBLE : View.GONE);
            manualToggle.setText(show ? "OCULTAR EMPAREJAMIENTO MANUAL" : "MOSTRAR EMPAREJAMIENTO MANUAL");
        });

        String pairingState = AdbCompat.isPaired(this)
                ? "Pavo ya está emparejado; puedes volver a conectar."
                : AdbCompat.hasIdentity(this)
                    ? "Hay una identidad ADB guardada; Pavo intentará validarla y reconectar."
                    : "Aún no hay una identidad emparejada.";
        status = text("Estado: " + pairingState, 14, 0xFFFFD18A);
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
        if (!AdbEndpointProbe.isLoopbackPortOccupied(port)) {
            status.setText("El puerto " + port + " no está escuchando en 127.0.0.1. Comprueba que Depuración inalámbrica siga activa y que sea el puerto de emparejamiento.");
            return;
        }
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

    private void requestNotificationsAndStartPairing() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7413);
            return;
        }
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = manager.getNotificationChannel("pavo_adb_pairing");
            if (channel == null) {
                channel = new NotificationChannel("pavo_adb_pairing", "Emparejamiento ADB de Pavo", NotificationManager.IMPORTANCE_DEFAULT);
                channel.setDescription("Código de Depuración inalámbrica y estado de conexión.");
                manager.createNotificationChannel(channel);
            }
            if (channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
                status.setText("El canal de notificaciones de emparejamiento está bloqueado. Actívalo o utiliza el modo manual.");
                Intent settings = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID, "pavo_adb_pairing");
                startActivity(settings);
                return;
            }
        }
        if (Build.VERSION.SDK_INT >= 24 && !manager.areNotificationsEnabled()) {
            status.setText("Las notificaciones de Pavo están desactivadas. Actívalas para poder introducir el código desde el panel de notificaciones; también puedes usar el modo manual.");
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            return;
        }
        startNotificationPairing();
    }

    private void startNotificationPairing() {
        try {
            AdbPairingService.start(this);
            status.setText("Pavo está buscando el servicio de emparejamiento. Abre Depuración inalámbrica → Emparejar dispositivo con código y responde a la notificación de Pavo.");
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (Throwable error) {
            status.setText("No se pudo iniciar el emparejamiento por notificación: " + error.getClass().getSimpleName());
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != 7413) return;
        if (grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startNotificationPairing();
        } else if (status != null) {
            status.setText("Sin permiso de notificaciones no se puede mostrar el campo para introducir el código. Concede el permiso o utiliza el modo manual.");
            if (Build.VERSION.SDK_INT >= 26) {
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            }
        }
    }

    private void connect() {
        final int port;
        try { port = Integer.parseInt(sessionPort.getText().toString().trim()); }
        catch (Exception error) { status.setText("Introduce el puerto de conexión de Depuración inalámbrica."); return; }
        if (!AdbEndpointProbe.isLoopbackPortOccupied(port)) {
            status.setText("El puerto " + port + " no está escuchando en 127.0.0.1. Comprueba que Depuración inalámbrica siga activa y que sea el puerto de conexión.");
            return;
        }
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
