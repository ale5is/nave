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
    private Button rootFpsButton;
    private TextView rootFpsStatus;
    private final android.os.Handler handler = new android.os.Handler();
    private final Runnable refresh = new Runnable() {
        @Override public void run() { refreshMetrics(); handler.postDelayed(this, 1500); }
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
        subtitle.setPadding(0,4,0,12);
        layout.addView(subtitle);

        metrics = new TextView(this);
        metrics.setTextColor(0xFFEAF2FF);
        metrics.setTextSize(15);
        metrics.setPadding(0, 18, 0, 18);
        layout.addView(metrics);

        addButton(layout, "CONFIGURAR RESOLUCIÓN Y DPI",
                () -> startActivity(new Intent(this, DisplayTuningActivity.class)));
        addButton(layout, "CONTROL TÉRMICO",
                () -> startActivity(new Intent(this, ThermalGuardActivity.class)));
        overlayButton = new Button(this);
        overlayButton.setOnClickListener(v -> toggleOverlay());
        layout.addView(overlayButton);
        updateOverlayButton();
        addButton(layout, "GESTOR DE APLICACIONES",
                () -> startActivity(new Intent(this, AppManagerActivity.class)));
        addButton(layout, "PERFILES GRÁFICOS POR JUEGO",
                () -> startActivity(new Intent(this, GameGraphicsActivity.class)));
        addButton(layout, "DIAGNÓSTICO OPENGL ES Y TEXTURAS",
                () -> startActivity(new Intent(this, OpenGlDiagnosticsActivity.class)));
        addButton(layout, "CAPA GLES NATIVA POR JUEGO · ROOT",
                () -> startActivity(new Intent(this, GlesLayerActivity.class)));

        rootFpsButton = new Button(this);
        rootFpsButton.setOnClickListener(v -> toggleFpsRootMode());
        layout.addView(rootFpsButton);
        rootFpsStatus = new TextView(this);
        rootFpsStatus.setTextColor(0xFF9FB4CE);
        rootFpsStatus.setPadding(4, 2, 4, 12);
        layout.addView(rootFpsStatus);
        RootShell.setUseRoot(getSharedPreferences("pavo_overlay", MODE_PRIVATE)
                .getBoolean("use_root_fps", false));
        updateRootFpsButton();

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
        android.content.SharedPreferences p = getSharedPreferences("display_profiles", MODE_PRIVATE);
        if (p.getBoolean("first_setup_seen", false)) return;
        p.edit().putBoolean("first_setup_seen", true).apply();
        new AlertDialog.Builder(this)
                .setTitle("Configura tu pantalla")
                .setMessage("Puedes elegir un perfil adaptado al tamaño de tu celular o introducir resolución y DPI personalizados. Esta opción requiere Root para aplicar cambios.")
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
                + "\n" + DeviceMetrics.frequency() + "\n" + DeviceMetrics.gpu() + "\n" + DeviceMetrics.memory(this)
                + "\n" + DeviceMetrics.temperature() + "\n\n" + KernelInspector.cpuPolicies());
    }

    private void toggleOverlay() {
        android.content.SharedPreferences p = getSharedPreferences("pavo_overlay", MODE_PRIVATE);
        if (p.getBoolean("running", false)) {
            stopService(new Intent(this, OverlayService.class));
            p.edit().putBoolean("running", false).apply();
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

    private void toggleFpsRootMode() {
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_overlay", MODE_PRIVATE);
        if (RootShell.isRootMode()) {
            RootShell.setUseRoot(false);
            prefs.edit().putBoolean("use_root_fps", false).apply();
            updateRootFpsButton();
            android.widget.Toast.makeText(this, "Medidor en modo SIN ROOT", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        rootFpsButton.setEnabled(false);
        rootFpsButton.setText("SOLICITANDO ROOT A MAGISK…");
        RootShell.retryRootAuthorization();
        new Thread(() -> {
            boolean granted = RootShell.isAvailable();
            runOnUiThread(() -> {
                rootFpsButton.setEnabled(true);
                if (granted) {
                    RootShell.setUseRoot(true);
                    prefs.edit().putBoolean("use_root_fps", true).apply();
                    android.widget.Toast.makeText(this, "Root concedido: medidor en modo ROOT", android.widget.Toast.LENGTH_LONG).show();
                } else {
                    RootShell.setUseRoot(false);
                    prefs.edit().putBoolean("use_root_fps", false).apply();
                    android.widget.Toast.makeText(this, "Magisk no concedió root. Sigue disponible el modo SIN ROOT.", android.widget.Toast.LENGTH_LONG).show();
                }
                updateRootFpsButton();
            });
        }, "PavoRootAuthorization").start();
    }

    private void updateRootFpsButton() {
        if (rootFpsButton == null) return;
        boolean enabled = RootShell.isRootMode();
        rootFpsButton.setText(enabled ? "DESACTIVAR ROOT · PROBAR SIN ROOT" : "ACTIVAR ROOT · PROBAR CON MAGISK");
        if (rootFpsStatus != null) rootFpsStatus.setText(enabled
                ? "Modo de medición: ROOT (su / Magisk)"
                : "Modo de medición: SIN ROOT (shell normal)");
    }

    @Override protected void onResume() {
        super.onResume();
        updateOverlayButton();
        updateRootFpsButton();
    }

    private void startOverlay() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent i = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        getSharedPreferences("pavo_overlay", MODE_PRIVATE).edit().putBoolean("running", true).apply();
        updateOverlayButton();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(refresh);
        super.onDestroy();
    }
}
