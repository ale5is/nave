package com.pavo.gamebooster;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private TextView metrics;
    private Button overlayButton;
    private Button rootModeButton;
    private Button connectionButton;
    private TextView rootModeStatus;
    private boolean setupConfirmationVisible;

    private static final int SHIZUKU_PERMISSION_REQUEST = 7401;
    private final Shizuku.OnBinderReceivedListener shizukuBinderReceived = () -> {
        if (connectionButton != null) updateConnectionButton();
    };
    private final Shizuku.OnBinderDeadListener shizukuBinderDead = () -> runOnUiThread(() -> {
        if (connectionButton != null) updateConnectionButton();
    });
    private final Shizuku.OnRequestPermissionResultListener shizukuPermissionResult = (requestCode, grantResult) -> {
        if (requestCode != SHIZUKU_PERMISSION_REQUEST) return;
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            ShizukuCommandClient.connect(this);
            runOnUiThread(() -> {
                updateConnectionButton();
                android.widget.Toast.makeText(this, "Permiso Shizuku concedido. Conectando servicio sin Root…", android.widget.Toast.LENGTH_LONG).show();
            });
        } else {
            runOnUiThread(() -> android.widget.Toast.makeText(this,
                    "Shizuku no concedió permiso. FPS y resolución sin Root no estarán disponibles.",
                    android.widget.Toast.LENGTH_LONG).show());
        }
    };

    private final android.os.Handler handler = new android.os.Handler();
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            refreshMetrics();
            updateConnectionButton();
            handler.postDelayed(this, 1500);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 24, 24, 24);
        layout.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText("PAVO GAME BOOSTER");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(25);
        layout.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Rendimiento · pantalla · temperatura · aplicaciones");
        subtitle.setTextColor(0xFF9FB4CE);
        subtitle.setPadding(0, 4, 0, 12);
        layout.addView(subtitle);

        connectionButton = new Button(this);
        connectionButton.setText("CONECTAR ADB AUTOMÁTICAMENTE");
        connectionButton.setOnClickListener(v -> connectConnection());
        layout.addView(connectionButton);
        updateConnectionButton();

        metrics = new TextView(this);
        metrics.setTextColor(0xFFEAF2FF);
        metrics.setTextSize(15);
        metrics.setPadding(0, 18, 0, 18);
        layout.addView(metrics);

        rootModeButton = new Button(this);
        rootModeButton.setOnClickListener(v -> toggleAppRootMode());
        layout.addView(rootModeButton);
        rootModeStatus = new TextView(this);
        rootModeStatus.setTextColor(0xFF9FB4CE);
        rootModeStatus.setPadding(4, 2, 4, 12);
        layout.addView(rootModeStatus);

        // Root is opt-in per app session. No screen or feature may request su
        // implicitly; only the button above can ask Magisk for authorization.
        RootShell.setUseRoot(false);
        getSharedPreferences("pavo_overlay", MODE_PRIVATE).edit()
                .putBoolean("use_root_app", false).apply();
        updateRootModeButton();

        addButton(layout, "CONFIGURAR RESOLUCIÓN Y DPI",
                () -> startActivity(new Intent(this, DisplayTuningActivity.class)));

        overlayButton = new Button(this);
        overlayButton.setOnClickListener(v -> toggleOverlay());
        layout.addView(overlayButton);
        updateOverlayButton();

        addButton(layout, "CONFIGURAR SUPERPOSICIÓN",
                () -> startActivity(new Intent(this, OverlaySettingsActivity.class)));
        addButton(layout, "GESTOR DE APLICACIONES",
                () -> startActivity(new Intent(this, AppManagerActivity.class)));
        addButton(layout, "PERFILES GRÁFICOS POR JUEGO",
                () -> startActivity(new Intent(this, GameGraphicsActivity.class)));

        TextView warning = new TextView(this);
        warning.setText("\nPavo no modifica frecuencias, voltajes ni límites térmicos. Sin Root, prueba primero ADB local en Android 5–10, ADB inalámbrico integrado en Android 11+ y Shizuku como alternativa en Android 7–10 cuando ADB local no esté disponible. Android 5/6 requiere Root o Accesibilidad si el firmware no expone ADB local.");
        warning.setTextColor(0xFFFFD18A);
        layout.addView(warning);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 24) {
            Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceived);
            Shizuku.addBinderDeadListener(shizukuBinderDead);
            Shizuku.addRequestPermissionResultListener(shizukuPermissionResult);
        }
        if (ShizukuCommandClient.isConnected()) updateConnectionButton();
        handler.post(refresh);
        showFirstConnectionSetup();
        if (getSharedPreferences("pavo_adb_pairing", MODE_PRIVATE)
                .getBoolean("first_connection_setup_done", false)) autoReconnectSavedConnection();
    }

    private void showFirstConnectionSetup() {
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_adb_pairing", MODE_PRIVATE);
        if (prefs.getBoolean("first_connection_setup_done", false)) return;
        String instructions = Build.VERSION.SDK_INT >= 30
                ? "Antes de conectar por primera vez:\n\n"
                    + "1. Si aún no aparecen, activa las Opciones de desarrollador (pulsa siete veces Número de compilación en Información del dispositivo).\n"
                    + "2. En Opciones de desarrollador activa DEPURACIÓN INALÁMBRICA.\n"
                    + "3. Vuelve a Pavo y pulsa OK. Pavo abrirá el emparejamiento y conectará automáticamente."
                : "Antes de conectar por primera vez:\n\n"
                    + "1. Activa las Opciones de desarrollador (pulsa siete veces Número de compilación en Información del dispositivo).\n"
                    + "2. En Opciones de desarrollador activa DEPURACIÓN USB.\n"
                    + "3. Vuelve a Pavo y pulsa OK. Pavo buscará automáticamente el ADB local integrado.\n\n"
                    + "Android 5–10 no incluye Depuración inalámbrica; si el fabricante no expone ADB local, Pavo indicará la alternativa disponible."
                ;
        new AlertDialog.Builder(this)
                .setTitle("CONFIGURA LA CONEXIÓN DE PAVO")
                .setMessage(instructions)
                .setNegativeButton("MÁS TARDE", null)
                .setNeutralButton(Build.VERSION.SDK_INT >= 30
                        ? "ACTIVAR DEPURACIÓN INALÁMBRICA" : "ACTIVAR DEPURACIÓN USB", (d, w) -> {
                    prefs.edit().putBoolean("first_connection_setup_pending", true).apply();
                    try { startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
                    catch (Throwable error) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                })
                .setPositiveButton("OK · CONECTAR", (d, w) -> {
                    prefs.edit().putBoolean("first_connection_setup_done", true).apply();
                    connectConnection();
                })
                .show();
    }

    private void autoReconnectSavedConnection() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (AdbCompat.hasIdentity(this)) {
                try { AdbPairingService.start(this); }
                catch (Throwable error) { android.util.Log.w("PavoConnection", "Could not restart saved wireless ADB session", error); }
            }
            return;
        }
        if (!LegacyAdbClient.isSupported()) return;
        new Thread(() -> {
            String error = LegacyAdbClient.connect(this);
            runOnUiThread(() -> {
                updateConnectionButton();
                if (error == null) android.widget.Toast.makeText(this,
                        "ADB local reconectado automáticamente.", android.widget.Toast.LENGTH_SHORT).show();
            });
        }, "PavoAdbAutoReconnect").start();
    }

    private void addButton(LinearLayout layout, String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        layout.addView(button);
    }

    private void refreshMetrics() {
        metrics.setText(DeviceMetrics.device() + "\n\n" + DeviceMetrics.cpu()
                + "\n" + DeviceMetrics.frequency() + "\n" + DeviceMetrics.gpu()
                + "\n" + DeviceMetrics.memory(this) + "\n" + DeviceMetrics.temperature()
                + "\n\n" + KernelInspector.cpuPolicies());
    }

    private void toggleOverlay() {
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_overlay", MODE_PRIVATE);
        if (prefs.getBoolean("running", false)) {
            stopService(new Intent(this, OverlayService.class));
            prefs.edit().putBoolean("running", false).apply();
        } else {
            startOverlay();
        }
        updateOverlayButton();
    }

    private void updateOverlayButton() {
        if (overlayButton == null) return;
        boolean running = getSharedPreferences("pavo_overlay", MODE_PRIVATE).getBoolean("running", false);
        overlayButton.setText(running ? "APAGAR MONITOR FPS" : "ENCENDER MONITOR FPS");
    }

    private void toggleAppRootMode() {
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_overlay", MODE_PRIVATE);
        if (RootShell.isRootMode()) {
            // Disable SurfaceFlinger timestats while the authorized root session
            // is still available, then close that session for every feature.
            FpsReader.stop();
            RootShell.setUseRoot(false);
            prefs.edit().putBoolean("use_root_app", false).apply();
            updateRootModeButton();
            restartOverlayIfRunning();
            android.widget.Toast.makeText(this, "Modo Root desactivado para toda la aplicación", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        rootModeButton.setEnabled(false);
        rootModeButton.setText("SOLICITANDO AUTORIZACIÓN A MAGISK…");
        new Thread(() -> {
            boolean granted = RootShell.requestRootAuthorization();
            runOnUiThread(() -> {
                rootModeButton.setEnabled(true);
                if (granted) {
                    RootShell.setUseRoot(true);
                    prefs.edit().putBoolean("use_root_app", true).apply();
                    restartOverlayIfRunning();
                    android.widget.Toast.makeText(this, "Root activado para Pavo Game Booster", android.widget.Toast.LENGTH_LONG).show();
                } else {
                    RootShell.setUseRoot(false);
                    prefs.edit().putBoolean("use_root_app", false).apply();
                    android.widget.Toast.makeText(this, "Magisk no concedió Root. La aplicación sigue en modo normal.", android.widget.Toast.LENGTH_LONG).show();
                }
                updateRootModeButton();
            });
        }, "PavoAppRootAuthorization").start();
    }

    private void restartOverlayIfRunning() {
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_overlay", MODE_PRIVATE);
        if (!prefs.getBoolean("running", false)) return;
        stopService(new Intent(this, OverlayService.class));
        prefs.edit().putBoolean("running", false).apply();
        handler.postDelayed(this::startOverlay, 400);
    }

    private void updateRootModeButton() {
        if (rootModeButton == null) return;
        boolean enabled = RootShell.isRootMode();
        rootModeButton.setText(enabled ? "DESACTIVAR MODO ROOT DE PAVO" : "ACTIVAR MODO ROOT DE PAVO");
        if (rootModeStatus != null) {
            rootModeStatus.setText(enabled
                    ? "Root activado globalmente: las funciones compatibles pueden usar Magisk."
                    : "Root desactivado: ninguna sección solicitará permisos Root. Usa Shizuku/ADB donde esté disponible.");
        }
    }

    private void connectConnection() {
        if (AdbCompat.isSupported()) {
            if (AdbCompat.hasIdentity(this)) {
                try {
                    AdbPairingService.start(this);
                    android.widget.Toast.makeText(this,
                            "Pavo está buscando el servicio ADB y reutilizará el emparejamiento guardado.",
                            android.widget.Toast.LENGTH_LONG).show();
                } catch (Throwable error) {
                    android.widget.Toast.makeText(this,
                            "No se pudo iniciar la conexión ADB: " + error.getClass().getSimpleName(),
                            android.widget.Toast.LENGTH_LONG).show();
                }
            } else {
                startActivity(new Intent(this, AdbSetupActivity.class));
            }
            return;
        }
        if (LegacyAdbClient.isSupported()) {
            connectionButton.setEnabled(false);
            connectionButton.setText("CONECTANDO ADB LOCAL…");
            new Thread(() -> {
                String error = LegacyAdbClient.connect(this);
                runOnUiThread(() -> {
                    connectionButton.setEnabled(true);
                    if (error == null) {
                        updateConnectionButton();
                        android.widget.Toast.makeText(this,
                                "ADB local conectado y autenticado como UID shell 2000. Pavo no necesita Shizuku.",
                                android.widget.Toast.LENGTH_LONG).show();
                    } else if (Build.VERSION.SDK_INT >= 24) {
                        android.widget.Toast.makeText(this,
                                "ADB local no disponible: " + error + ". Se intentará Shizuku como alternativa.",
                                android.widget.Toast.LENGTH_LONG).show();
                        connectShizukuFallback();
                    } else {
                        updateConnectionButton();
                        android.widget.Toast.makeText(this,
                                "ADB local no disponible: " + error + ". En Android 5/6 usa Root o Accesibilidad.",
                                android.widget.Toast.LENGTH_LONG).show();
                        showPre24AdbFallbackOptions();
                    }
                });
            }, "PavoLegacyAdbConnect").start();
            return;
        }
        connectShizukuFallback();
    }

    private void connectShizukuFallback() {
        try {
            if (Build.VERSION.SDK_INT < 24) {
                showPre24AdbFallbackOptions();
                return;
            }
            if (!Shizuku.pingBinder()) {
                new AlertDialog.Builder(this).setTitle("ADB local no disponible")
                        .setMessage("Activa Depuración USB o inalámbrica en Opciones de desarrollador y vuelve a comprobar. Si el fabricante no expone ADB local, Android 7–10 puede usar Shizuku iniciado mediante un método compatible, normalmente ADB desde un ordenador.")
                        .setNegativeButton("CANCELAR", null)
                        .setNeutralButton("OPCIONES DE DESARROLLADOR", (d, w) ->
                                startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)))
                        .setPositiveButton("ABRIR SHIZUKU", (d, w) -> openShizukuApp())
                        .show();
                return;
            }
            if (Shizuku.isPreV11()) {
                android.widget.Toast.makeText(this, "Actualiza Shizuku a una versión compatible con UserService.", android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            if (Shizuku.getUid() != 2000) {
                android.widget.Toast.makeText(this,
                        "Para no usar Root, inicia Shizuku desde Depuración inalámbrica (UID shell 2000).",
                        android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST);
                connectionButton.setText("ESPERANDO PERMISO DE SHIZUKU…");
                return;
            }
            ShizukuCommandClient.connect(this);
            updateConnectionButton();
            android.widget.Toast.makeText(this,
                    "Conectando Shizuku. Ya puedes iniciar el monitor FPS sin captura de pantalla.",
                    android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable error) {
            android.widget.Toast.makeText(this, "No se pudo conectar Shizuku: "
                    + error.getClass().getSimpleName(), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void showPre24AdbFallbackOptions() {
        new AlertDialog.Builder(this).setTitle("ADB local no disponible")
                .setMessage("Activa Depuración USB en Opciones de desarrollador y vuelve a comprobar. Si el firmware no expone ADB local, Android 5/6 no admite Shizuku en esta integración: utiliza Root o Accesibilidad.")
                .setNegativeButton("CANCELAR", null)
                .setNeutralButton("OPCIONES DE DESARROLLADOR", (d, w) ->
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)))
                .setPositiveButton("ACCESIBILIDAD", (d, w) ->
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .show();
    }

    private void openShizukuApp() {
        Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if (launch != null) startActivity(launch);
        else startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")));
        android.widget.Toast.makeText(this,
                "Inicia el servidor Shizuku con un método compatible y vuelve a Pavo para conceder el permiso.",
                android.widget.Toast.LENGTH_LONG).show();
    }

    private void updateConnectionButton() {
        if (connectionButton == null) return;
        if (AdbCompat.isSupported()) {
            connectionButton.setText(AdbCompat.isConnected()
                    ? "ADB CONECTADO · SIN ROOT"
                    : AdbCompat.hasIdentity(this)
                        ? "CONECTAR ADB AUTOMÁTICAMENTE"
                        : "EMPAREJAR Y CONECTAR ADB");
        } else if (LegacyAdbClient.isConnected()) {
            connectionButton.setText(ShizukuCommandClient.isShizukuConnected()
                    ? "ADB LOCAL + SHIZUKU DE RESPALDO"
                    : "ADB LOCAL CONECTADO · SIN ROOT");
        } else if (Build.VERSION.SDK_INT >= 24 && ShizukuCommandClient.isConnected()) {
            connectionButton.setText("SHIZUKU CONECTADO · RESPALDO ADB");
        } else {
            connectionButton.setText(Build.VERSION.SDK_INT >= 24
                    ? "CONECTAR ADB LOCAL · AUTOMÁTICO"
                    : "CONECTAR ADB LOCAL · AUTOMÁTICO");
        }
    }

    @Override protected void onResume() {
        super.onResume();
        getSharedPreferences("pavo_adb_pairing", MODE_PRIVATE).edit()
                .putBoolean("keepalive_until_foreground", false).apply();
        updateOverlayButton();
        updateRootModeButton();
        updateConnectionButton();
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_adb_pairing", MODE_PRIVATE);
        if (prefs.getBoolean("first_connection_setup_pending", false) && !setupConfirmationVisible) {
            prefs.edit().putBoolean("first_connection_setup_pending", false).apply();
            setupConfirmationVisible = true;
            new AlertDialog.Builder(this).setTitle("¿YA ACTIVASTE LA DEPURACIÓN?")
                    .setMessage("Cuando hayas activado la opción indicada en los ajustes, pulsa OK para que Pavo conecte automáticamente.")
                    .setNegativeButton("VOLVER A AJUSTES", (d, w) -> {
                        setupConfirmationVisible = false;
                        prefs.edit().putBoolean("first_connection_setup_pending", true).apply();
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                    })
                    .setPositiveButton("OK · CONECTAR", (d, w) -> {
                        setupConfirmationVisible = false;
                        prefs.edit().putBoolean("first_connection_setup_done", true).apply();
                        connectConnection();
                    }).setOnCancelListener(d -> setupConfirmationVisible = false).show();
        }
    }

    private void startOverlay() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        // FPS is sampled through Pavo's local/integrated ADB, Shizuku fallback, or explicit Root mode.
        launchOverlayService();
    }

    private void launchOverlayService() {
        Intent service = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service); else startService(service);
        getSharedPreferences("pavo_overlay", MODE_PRIVATE).edit().putBoolean("running", true).apply();
        updateOverlayButton();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(refresh);
        if (Build.VERSION.SDK_INT >= 24) {
            Shizuku.removeBinderReceivedListener(shizukuBinderReceived);
            Shizuku.removeBinderDeadListener(shizukuBinderDead);
            Shizuku.removeRequestPermissionResultListener(shizukuPermissionResult);
        }
        super.onDestroy();
    }
}
