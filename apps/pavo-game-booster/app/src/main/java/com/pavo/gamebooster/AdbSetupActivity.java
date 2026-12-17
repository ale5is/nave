package com.pavo.gamebooster;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Guided Android 11+ Wireless debugging pairing and automatic reconnect screen. */
public class AdbSetupActivity extends LocalizedActivity {
    private TextView status;
    private Button connectButton;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!AdbCompat.isSupported()) { finish(); return; }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(22, 22, 22, 22);
        content.setBackgroundColor(0xFF101827);

        TextView title = text(tr("CONEXIÓN ADB AUTOMÁTICA"), 22, 0xFFFFFFFF);
        content.addView(title);
        TextView description = text(
                tr("Pavo utiliza la Depuración inalámbrica integrada de Android 11 o superior. ")
                + tr("La primera vez debes emparejarlo una sola vez; después Pavo conserva su identidad ")
                + tr("y vuelve a conectar automáticamente cuando Android cambia el puerto."),
                14, 0xFFB9C9DD);
        description.setPadding(0, 10, 0, 16);
        content.addView(description);

        status = text(currentStatus(), 14, 0xFFFFD18A);
        status.setPadding(0, 4, 0, 16);
        content.addView(status);

        connectButton = new Button(this);
        connectButton.setText(AdbCompat.hasIdentity(this)
                ? tr("CONECTAR AUTOMÁTICAMENTE")
                : tr("EMPAREJAR Y CONECTAR AUTOMÁTICAMENTE"));
        connectButton.setOnClickListener(v -> beginAutomaticConnection());
        content.addView(connectButton);

        Button settingsButton = new Button(this);
        settingsButton.setText(tr("ABRIR OPCIONES DE DESARROLLADOR"));
        settingsButton.setOnClickListener(v -> openDeveloperSettings());
        content.addView(settingsButton);

        Button back = new Button(this);
        back.setText(tr("VOLVER A PAVO"));
        back.setOnClickListener(v -> finish());
        content.addView(back);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);
    }

    private void beginAutomaticConnection() {
        if (AdbCompat.hasIdentity(this)) {
            status.setText(tr("Identidad de Pavo encontrada. Buscando automáticamente el servicio ADB…"));
            try { AdbPairingService.start(this); }
            catch (Throwable error) {
                status.setText(tr("No se pudo iniciar la conexión: ") + error.getClass().getSimpleName());
            }
            return;
        }
        requestNotificationsAndStartPairing();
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
                status.setText(tr("Activa las notificaciones de Pavo para recibir el código de emparejamiento."));
                startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID, "pavo_adb_pairing"));
                return;
            }
        }
        if (Build.VERSION.SDK_INT >= 24 && !manager.areNotificationsEnabled()) {
            status.setText(tr("Activa las notificaciones de Pavo para introducir el código de emparejamiento."));
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            return;
        }
        startPairingAndOpenSettings();
    }

    private void startPairingAndOpenSettings() {
        try {
            AdbPairingService.start(this);
            status.setText(tr("Pavo está esperando el código. En Depuración inalámbrica, pulsa ‘Emparejar dispositivo con código’; introduce los seis dígitos desde la notificación de Pavo. Después conectará automáticamente."));
            openDeveloperSettings();
        } catch (Throwable error) {
            status.setText(tr("No se pudo iniciar el emparejamiento: ") + error.getClass().getSimpleName());
        }
    }

    private void openDeveloperSettings() {
        try { startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
        catch (Throwable error) {
            new AlertDialog.Builder(this).setMessage(tr("No se pudieron abrir directamente las Opciones de desarrollador. Ábrelas desde Ajustes del sistema."))
                    .setPositiveButton("OK", null).show();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != 7413) return;
        if (grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startPairingAndOpenSettings();
        } else {
            status.setText(tr("Para emparejar automáticamente, concede a Pavo permiso para mostrar la notificación del código."));
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    private String currentStatus() {
        if (AdbCompat.isConnected()) return tr("Conectado a ADB como UID shell 2000.");
        if (AdbCompat.hasIdentity(this)) return tr("Pavo conserva su identidad RSA. Pulsa conectar para reutilizar el emparejamiento.");
        return tr("Aún no hay un emparejamiento guardado. Pavo lo configurará una sola vez.");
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
        if (AdbCompat.isConnected() && status != null)
            status.setText(tr("Sesión ADB activa. Puedes volver a conectar automáticamente si el servicio se reinició."));
    }
}
