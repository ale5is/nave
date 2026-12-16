package com.pavo.gamebooster;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView metrics;
    private Button overlayButton;
    private Button rootModeButton;
    private TextView rootModeStatus;

    private static final int REQUEST_SCREEN_CAPTURE = 401;
    private static final String EXTRA_PROJECTION_RESULT = "pavo_projection_result";
    private static final String EXTRA_PROJECTION_DATA = "pavo_projection_data";

    private final android.os.Handler handler = new android.os.Handler();
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            refreshMetrics();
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
        warning.setText("\nPavo no modifica frecuencias, voltajes ni límites térmicos. Las funciones avanzadas dependen de Android, Root y del fabricante.");
        warning.setTextColor(0xFFFFD18A);
        layout.addView(warning);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        handler.post(refresh);
        showFirstResolutionSetup();
    }

    private void showFirstResolutionSetup() {
        android.content.SharedPreferences prefs = getSharedPreferences("display_profiles", MODE_PRIVATE);
        if (prefs.getBoolean("first_setup_seen", false)) return;
        prefs.edit().putBoolean("first_setup_seen", true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Configura tu pantalla")
                .setMessage("Puedes cambiar resolución y DPI con Shizuku (ADB, sin root) o activar el modo Root desde el botón principal de Pavo.")
                .setNegativeButton("MÁS TARDE", null)
                .setPositiveButton("CONFIGURAR", (d, w) ->
                        startActivity(new Intent(this, DisplayTuningActivity.class)))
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

    @Override protected void onResume() {
        super.onResume();
        updateOverlayButton();
        updateRootModeButton();
    }

    private void startOverlay() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_overlay", MODE_PRIVATE);
        boolean needsScreenCapture = prefs.getBoolean("show_fps", true) && !RootShell.isRootMode();
        if (needsScreenCapture) {
            android.media.projection.MediaProjectionManager manager =
                    (android.media.projection.MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_SCREEN_CAPTURE);
            return;
        }
        launchOverlayService(Activity.RESULT_CANCELED, null);
    }

    private void launchOverlayService(int resultCode, Intent projectionData) {
        Intent service = new Intent(this, OverlayService.class);
        if (projectionData != null) {
            service.putExtra(EXTRA_PROJECTION_RESULT, resultCode);
            service.putExtra(EXTRA_PROJECTION_DATA, projectionData);
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service); else startService(service);
        getSharedPreferences("pavo_overlay", MODE_PRIVATE).edit().putBoolean("running", true).apply();
        updateOverlayButton();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SCREEN_CAPTURE) return;
        if (resultCode == Activity.RESULT_OK && data != null) {
            launchOverlayService(resultCode, data);
        } else {
            android.widget.Toast.makeText(this,
                    "Sin permiso de captura no se puede medir FPS reales sin ROOT.",
                    android.widget.Toast.LENGTH_LONG).show();
            launchOverlayService(Activity.RESULT_CANCELED, null);
        }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(refresh);
        super.onDestroy();
    }
}
