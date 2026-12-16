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

        Button root = new Button(this);
        root.setText("COMPROBAR ROOT");
        root.setOnClickListener(v -> new Thread(() -> {
            boolean granted = RootShell.isAvailable();
            runOnUiThread(() -> metrics.setText(metrics.getText() + "\nRoot: " + (granted ? "concedido" : "no disponible")));
        }).start());
        layout.addView(root);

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

    private void toggleOverlay() {\n        android.content.SharedPreferences p = getSharedPreferences("pavo_overlay", MODE_PRIVATE);\n        if (p.getBoolean("running", false)) {\n            stopService(new Intent(this, OverlayService.class));\n            p.edit().putBoolean("running", false).apply();\n        } else {\n            startOverlay();\n        }\n        updateOverlayButton();\n    }\n\n    private void updateOverlayButton() {\n        if (overlayButton == null) return;\n        boolean running = getSharedPreferences("pavo_overlay", MODE_PRIVATE).getBoolean("running", false);\n        overlayButton.setText(running ? "APAGAR MONITOR FPS" : "ENCENDER MONITOR FPS");\n    }\n\n    @Override protected void onResume() {\n        super.onResume();\n        updateOverlayButton();\n    }\n\n    private void startOverlay() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent i = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);\n        getSharedPreferences("pavo_overlay", MODE_PRIVATE).edit().putBoolean("running", true).apply();\n        updateOverlayButton();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(refresh);
        super.onDestroy();
    }
}
