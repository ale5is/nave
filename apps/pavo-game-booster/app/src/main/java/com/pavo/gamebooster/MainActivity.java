package com.pavo.gamebooster;

import android.app.Activity;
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
        title.setTextSize(24);
        layout.addView(title);

        metrics = new TextView(this);
        metrics.setTextColor(0xFFEAF2FF);
        metrics.setTextSize(16);
        metrics.setPadding(0, 28, 0, 28);
        layout.addView(metrics);

        addButton(layout, "CONTROL TÉRMICO Y RENDIMIENTO SOSTENIDO",
                () -> startActivity(new Intent(this, ThermalGuardActivity.class)));
        addButton(layout, "ACTIVAR MONITOR FLOTANTE", this::startOverlay);

        Button root = new Button(this);
        root.setText("COMPROBAR ROOT");
        root.setOnClickListener(v -> new Thread(() -> {
            boolean granted = RootShell.isAvailable();
            runOnUiThread(() -> metrics.setText(metrics.getText() + "\nRoot: " + (granted ? "concedido" : "no disponible")));
        }).start());
        layout.addView(root);

        addButton(layout, "GESTOR DE APLICACIONES",
                () -> startActivity(new Intent(this, AppManagerActivity.class)));
        addButton(layout, "RESOLUCIÓN Y GRÁFICOS",
                () -> startActivity(new Intent(this, DisplayTuningActivity.class)));
        addButton(layout, "PERFILES GRÁFICOS POR JUEGO",
                () -> startActivity(new Intent(this, GameGraphicsActivity.class)));
        addButton(layout, "DIAGNÓSTICO OPENGL ES Y TEXTURAS",
                () -> startActivity(new Intent(this, OpenGlDiagnosticsActivity.class)));
        addButton(layout, "CAPA GLES NATIVA POR JUEGO · ROOT",
                () -> startActivity(new Intent(this, GlesLayerActivity.class)));

        Button fps = new Button(this);
        fps.setText("MEDIR FPS DEL JUEGO");
        fps.setOnClickListener(v -> new Thread(() -> {
            String result = FpsReader.sample();
            runOnUiThread(() -> metrics.setText(metrics.getText() + "\n\n" + result));
        }).start());
        layout.addView(fps);

        TextView warning = new TextView(this);
        warning.setText("\nNo modifica governors, voltajes ni límites térmicos. Los controles gráficos avanzados dependen de Root y de las funciones que implemente el fabricante.");
        warning.setTextColor(0xFFFFD18A);
        layout.addView(warning);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        handler.post(refresh);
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

    private void startOverlay() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent i = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(refresh);
        super.onDestroy();
    }
}
