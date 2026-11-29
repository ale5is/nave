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

        Button overlay = new Button(this);
        overlay.setText("ACTIVAR MONITOR FLOTANTE");
        overlay.setOnClickListener(v -> startOverlay());
        layout.addView(overlay);

        Button root = new Button(this);
        root.setText("COMPROBAR ROOT");
        root.setOnClickListener(v -> new Thread(() -> {
            boolean granted = RootShell.isAvailable();
            runOnUiThread(() -> metrics.setText(metrics.getText() + "\nRoot: " + (granted ? "concedido" : "no disponible")));
        }).start());
        layout.addView(root);

        Button apps = new Button(this);
        apps.setText("GESTOR DE APLICACIONES");
        apps.setOnClickListener(v -> startActivity(new Intent(this, AppManagerActivity.class)));
        layout.addView(apps);

        Button display = new Button(this);
        display.setText("RESOLUCIÓN Y GRÁFICOS");
        display.setOnClickListener(v -> startActivity(new Intent(this, DisplayTuningActivity.class)));
        layout.addView(display);

        Button graphics = new Button(this);
        graphics.setText("PERFILES GRÁFICOS POR JUEGO");
        graphics.setOnClickListener(v -> startActivity(new Intent(this, GameGraphicsActivity.class)));
        layout.addView(graphics);

        Button gl = new Button(this);
        gl.setText("DIAGNÓSTICO OPENGL ES Y TEXTURAS");
        gl.setOnClickListener(v -> startActivity(new Intent(this, OpenGlDiagnosticsActivity.class)));
        layout.addView(gl);

        Button layer = new Button(this);
        layer.setText("CAPA GLES NATIVA POR JUEGO · ROOT");
        layer.setOnClickListener(v -> startActivity(new Intent(this, GlesLayerActivity.class)));
        layout.addView(layer);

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
