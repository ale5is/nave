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
    private static final int REQUEST_SCREEN_CAPTURE = 401;
    private static final String EXTRA_PROJECTION_RESULT = "pavo_projection_result";
    private static final String EXTRA_PROJECTION_DATA = "pavo_projection_data";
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

    private void addOverlayOptions(LinearLayout layout) {
        TextView heading = new TextView(this);
        heading.setText("\nQUÉ MOSTRAR EN EL OVERLAY");
        heading.setTextColor(0xFFFFFFFF);
        heading.setTextSize(17);
        heading.setPadding(0, 16, 0, 4);
        layout.addView(heading);

        TextView hint = new TextView(this);
        hint.setText("Activa solo las métricas que quieras ver. Los cambios se guardan automáticamente.");
        hint.setTextColor(0xFF9FB4CE);
        hint.setPadding(0, 0, 0, 8);
        layout.addView(hint);

        android.content.SharedPreferences prefs = getSharedPreferences("pavo_overlay", MODE_PRIVATE);
        addOverlayOption(layout, prefs, "show_fps", "FPS del juego", true);
        addOverlayOption(layout, prefs, "show_root_mode", "Indicador ROOT / SIN ROOT", true);
        addOverlayOption(layout, prefs, "show_ram", "Uso de RAM", true);
        addOverlayOption(layout, prefs, "show_cpu", "Uso de CPU", true);
        addOverlayOption(layout, prefs, "show_cpu_frequency", "Frecuencia de CPU", false);
        addOverlayOption(layout, prefs, "show_gpu", "Uso / frecuencia de GPU", true);
        addOverlayOption(layout, prefs, "show_temperature", "Temperatura del dispositivo", false);
    }

    private void addOverlayOption(LinearLayout layout,
            android.content.SharedPreferences prefs, String key, String label, boolean defaultValue) {
        android.widget.CheckBox option = new android.widget.CheckBox(this);
        option.setText(label);
        option.setTextColor(0xFFEAF2FF);
        option.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFF63A8FF));
        option.setChecked(prefs.getBoolean(key, defaultValue));
        option.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean(key, checked).apply());
        layout.addView(option);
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
            restartOverlayIfRunning();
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
                    restartOverlayIfRunning();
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

    private void restartOverlayIfRunning() {
        android.content.SharedPreferences prefs = getSharedPreferences("pavo_overlay", MODE_PRIVATE);
        if (!prefs.getBoolean("running", false)) return;
        stopService(new Intent(this, OverlayService.class));
        prefs.edit().putBoolean("running", false).apply();
        handler.postDelayed(this::startOverlay, 400);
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
        Intent i = new Intent(this, OverlayService.class);
        if (projectionData != null) {
            i.putExtra(EXTRA_PROJECTION_RESULT, resultCode);
            i.putExtra(EXTRA_PROJECTION_DATA, projectionData);
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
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
