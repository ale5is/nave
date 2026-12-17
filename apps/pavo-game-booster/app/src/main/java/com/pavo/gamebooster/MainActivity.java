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
    private Button shizukuButton;
    private TextView rootModeStatus;

    private static final int SHIZUKU_PERMISSION_REQUEST = 7401;
    private final Shizuku.OnBinderReceivedListener shizukuBinderReceived = () -> {
        if (shizukuButton != null) shizukuButton.setText("SHIZUKU DISPONIBLE · CONECTAR");
    };
    private final Shizuku.OnBinderDeadListener shizukuBinderDead = () -> runOnUiThread(() -> {
        if (shizukuButton != null) shizukuButton.setText("CONECTAR SHIZUKU · SIN ROOT");
    });
    private final Shizuku.OnRequestPermissionResultListener shizukuPermissionResult = (requestCode, grantResult) -> {
        if (requestCode != SHIZUKU_PERMISSION_REQUEST) return;
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            ShizukuCommandClient.connect(this);
            runOnUiThread(() -> {
                updateShizukuButton();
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
            updateShizukuButton();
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

        shizukuButton = new Button(this);
        shizukuButton.setOnClickListener(v -> connectShizuku());
        layout.addView(shizukuButton);
        updateShizukuButton();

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
        warning.setText("\nPavo no modifica frecuencias, voltajes ni límites térmicos. FPS y resolución usan ADB integrado en Android 11+ o Shizuku en Android 7–10, sin Root; otras funciones avanzadas dependen de Android, Root y del fabricante.");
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
        if (ShizukuCommandClient.isConnected()) updateShizukuButton();
        handler.post(refresh);
        showFirstConnectionSetup();
    }

    private void showFirstConnectionSetup() {
        if (Build.VERSION.SDK_INT < 24 || ShizukuCommandClient.isConnected()
                || (AdbCompat.isSupported() && AdbCompat.isConnected())) return;
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_adb_pairing", MODE_PRIVATE);
        if (prefs.getBoolean("first_connection_prompt_seen", false)) return;
        prefs.edit().putBoolean("first_connection_prompt_seen", true).apply();
        boolean paired = AdbCompat.isSupported() && AdbCompat.hasIdentity(this);
        new AlertDialog.Builder(this)
                .setTitle(paired ? "Vuelve a conectar ADB inalámbrico" : "Conecta Pavo de forma inalámbrica")
                .setMessage(AdbCompat.isSupported()
                        ? (paired
                            ? "Pavo ya conserva su identidad de emparejamiento. Para usar resolución y FPS sin Root, vuelve a conectar desde el botón ADB del menú principal. No necesitas volver a emparejar salvo que Android elimine el vínculo."
                            : "Para usar resolución y FPS sin Root, vincula Pavo una vez desde el botón ADB del menú principal. La conexión no es necesaria para iniciar Pavo ni para usar sus funciones básicas.")
                        : "Para usar resolución y FPS sin Root, inicia Shizuku y conecta desde el botón del menú principal. La pantalla de resolución no administra la conexión.")
                .setNegativeButton("MÁS TARDE", null)
                .setPositiveButton("IR A CONECTAR", (d, w) -> connectShizuku())
                .show();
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

    private void connectShizuku() {
        try {
            if (AdbCompat.isSupported()) {
                startActivity(new Intent(this, AdbSetupActivity.class));
                return;
            }
            if (Build.VERSION.SDK_INT < 24) {
                android.widget.Toast.makeText(this, "Esta integración de Shizuku requiere Android 7.0 o superior. En versiones anteriores Pavo sigue disponible, pero FPS sin Root no se activa.", android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            if (!Shizuku.pingBinder()) {
                Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                if (launch != null) startActivity(launch);
                else startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")));
                android.widget.Toast.makeText(this,
                        "Inicia Shizuku con Depuración inalámbrica y vuelve a pulsar CONECTAR.",
                        android.widget.Toast.LENGTH_LONG).show();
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
                shizukuButton.setText("ESPERANDO PERMISO DE SHIZUKU…");
                return;
            }
            ShizukuCommandClient.connect(this);
            updateShizukuButton();
            android.widget.Toast.makeText(this,
                    "Conectando Shizuku. Ya puedes iniciar el monitor FPS sin captura de pantalla.",
                    android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable error) {
            android.widget.Toast.makeText(this, "No se pudo conectar Shizuku: "
                    + error.getClass().getSimpleName(), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void updateShizukuButton() {
        if (shizukuButton == null) return;
        if (AdbCompat.isSupported()) {
            shizukuButton.setText(AdbCompat.isConnected()
                    ? "ADB INTEGRADO CONECTADO · SIN ROOT"
                    : "CONFIGURAR ADB INTEGRADO · SIN APP EXTRA");
        } else {
            shizukuButton.setText(ShizukuCommandClient.isConnected()
                    ? "SHIZUKU CONECTADO · FPS Y RESOLUCIÓN SIN ROOT"
                    : "CONECTAR SHIZUKU · SIN ROOT");
        }
    }

    @Override protected void onResume() {
        super.onResume();
        getSharedPreferences("pavo_adb_pairing", MODE_PRIVATE).edit()
                .putBoolean("keepalive_until_foreground", false).apply();
        updateOverlayButton();
        updateRootModeButton();
        updateShizukuButton();
    }

    private void startOverlay() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        // FPS is sampled through Shizuku (ADB shell) or the explicit global Root mode.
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
