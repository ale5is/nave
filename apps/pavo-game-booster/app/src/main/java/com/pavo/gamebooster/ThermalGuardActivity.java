package com.pavo.gamebooster;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

public class ThermalGuardActivity extends Activity {
    private final Handler handler = new Handler();
    private TextView report;
    private PowerManager powerManager;
    private Object thermalListener;
    private int thermalStatus = -1;
    private double minSensor = Double.NaN;
    private double maxSensor = Double.NaN;
    private long samples;
    private boolean listening;

    private final Runnable sampler = new Runnable() {
        @Override public void run() {
            sampleSensor();
            render();
            handler.postDelayed(this, 2000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText("THERMAL GUARD · CONTROL TÉRMICO");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(21);
        root.addView(title);

        report = new TextView(this);
        report.setTextColor(0xFFEAF2FF);
        report.setTextSize(16);
        report.setPadding(0, 18, 0, 18);
        root.addView(report);

        Button refresh = new Button(this);
        refresh.setText("ACTUALIZAR AHORA");
        refresh.setOnClickListener(v -> {
            sampleSensor();
            render();
        });
        root.addView(refresh);

        TextView note = new TextView(this);
        note.setText("\nEl estado térmico de Android indica el nivel de mitigación que comunica el fabricante. La temperatura máxima de /sys/class/thermal puede corresponder a CPU, GPU, batería u otro sensor: Android no garantiza su identificación. La temperatura de batería se muestra por separado. Pavo no cambia voltajes, frecuencias ni límites térmicos.");
        note.setTextColor(0xFFFFD18A);
        root.addView(note);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 29 && powerManager != null) {
            try { thermalStatus = ThermalApi29.currentStatus(powerManager); }
            catch (Exception ignored) { thermalStatus = -1; }
        }
        sampleSensor();
        render();
    }

    private void sampleSensor() {
        String value = DeviceMetrics.temperature();
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(-?[0-9]+(?:\\.[0-9]+)?)").matcher(value);
        if (matcher.find()) {
            try {
                double temperature = Double.parseDouble(matcher.group(1));
                if (temperature > -20 && temperature < 150) {
                    minSensor = Double.isNaN(minSensor) ? temperature : Math.min(minSensor, temperature);
                    maxSensor = Double.isNaN(maxSensor) ? temperature : Math.max(maxSensor, temperature);
                    samples++;
                }
            } catch (Exception ignored) {}
        }
    }

    private void render() {
        if (report == null) return;
        StringBuilder out = new StringBuilder();
        out.append("ESTADO TÉRMICO ANDROID\n");
        if (Build.VERSION.SDK_INT >= 29 && thermalStatus >= 0) {
            out.append(statusName(thermalStatus)).append(" · API oficial\n");
        } else if (Build.VERSION.SDK_INT < 29) {
            out.append("No disponible en Android ").append(Build.VERSION.SDK_INT)
                    .append(" · se usa lectura de sensores\n");
        } else {
            out.append("El fabricante no informa un estado térmico legible\n");
        }

        out.append("\nSENSORES\n");
        out.append(DeviceMetrics.temperature()).append("\n");
        if (samples > 0) {
            out.append(String.format(Locale.US, "Rango durante esta pantalla: %.1f–%.1f °C · %d muestras\n",
                    minSensor, maxSensor, samples));
        } else {
            out.append("Historial del sensor: N/D\n");
        }

        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int rawTemp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            if (rawTemp > 0) out.append(String.format(Locale.US, "Batería: %.1f °C\n", rawTemp / 10.0));
            else out.append("Batería: temperatura N/D\n");
            if (level >= 0 && scale > 0) out.append("Carga: ").append(Math.round(level * 100f / scale)).append("%");
            else out.append("Carga: N/D");
            out.append(plugged == 0 ? " · sin cargador\n" : " · conectada a alimentación\n");
        }

        out.append("\nENERGÍA\n");
        out.append("Ahorro de batería: ")
                .append(powerManager != null && powerManager.isPowerSaveMode() ? "activado" : "desactivado")
                .append("\n\nRECOMENDACIÓN\n").append(recommendation());
        report.setText(out.toString());
    }

    private String statusName(int status) {
        switch (status) {
            case PowerManager.THERMAL_STATUS_NONE: return "Normal · sin mitigación";
            case PowerManager.THERMAL_STATUS_LIGHT: return "Leve · vigilancia";
            case PowerManager.THERMAL_STATUS_MODERATE: return "Moderado · reducir carga";
            case PowerManager.THERMAL_STATUS_SEVERE: return "Severo · rendimiento limitado";
            case PowerManager.THERMAL_STATUS_CRITICAL: return "Crítico · enfriar el dispositivo";
            case PowerManager.THERMAL_STATUS_EMERGENCY: return "Emergencia térmica";
            case PowerManager.THERMAL_STATUS_SHUTDOWN: return "Riesgo de apagado";
            default: return "Desconocido";
        }
    }

    private String recommendation() {
        if (thermalStatus < 0) {
            return "No hay estado térmico oficial. Observa la tendencia de los sensores; no se aplican umbrales universales porque varían según el hardware.";
        }
        if (thermalStatus <= PowerManager.THERMAL_STATUS_LIGHT) {
            return "No se detecta una mitigación térmica importante. Mantén la configuración actual y vigila la tendencia.";
        }
        if (thermalStatus == PowerManager.THERMAL_STATUS_MODERATE) {
            return "Reduce la escala de renderizado o limita los FPS desde el perfil del juego. Evita activar más cargas en segundo plano.";
        }
        if (thermalStatus == PowerManager.THERMAL_STATUS_SEVERE) {
            return "Prioriza estabilidad: baja calidad/escala y FPS. Cierra cargas innecesarias y deja enfriar el equipo.";
        }
        return "Detén la sesión de juego y deja enfriar el dispositivo. No intentes anular la protección térmica del fabricante.";
    }

    private void startThermalListener() {
        if (Build.VERSION.SDK_INT >= 29 && powerManager != null && thermalListener == null) {
            try {
                thermalListener = ThermalApi29.register(powerManager, status -> {
                    thermalStatus = status;
                    render();
                });
                listening = thermalListener != null;
            } catch (Exception ignored) {
                thermalStatus = -1;
            }
        }
    }

    private void stopThermalListener() {
        if (Build.VERSION.SDK_INT >= 29 && powerManager != null && thermalListener != null) {
            try { ThermalApi29.unregister(powerManager, thermalListener); } catch (Exception ignored) {}
            thermalListener = null;
            listening = false;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        startThermalListener();
        handler.removeCallbacks(sampler);
        handler.post(sampler);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(sampler);
        stopThermalListener();
        super.onPause();
    }
}
