package com.pavo.gamebooster;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class OverlaySettingsActivity extends Activity {
    private static final String PREFS = "pavo_overlay";
    private SharedPreferences prefs;
    private TextView preview;
    private TextView customLabel;
    private SeekBar customSize;
    private RadioGroup sizes;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText("CONFIGURAR SUPERPOSICIÓN");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        root.addView(title);

        TextView description = new TextView(this);
        description.setText("Personaliza el tamaño y los datos del monitor. Los cambios se guardan automáticamente.");
        description.setTextColor(0xFF9FB4CE);
        description.setPadding(0, 8, 0, 16);
        root.addView(description);

        TextView sizeTitle = section("TAMAÑO");
        root.addView(sizeTitle);
        sizes = new RadioGroup(this);
        sizes.setOrientation(RadioGroup.VERTICAL);
        addSize("Pequeño", "small");
        addSize("Mediano", "medium");
        addSize("Grande", "large");
        addSize("Personalizado", "custom");
        root.addView(sizes);

        customLabel = new TextView(this);
        customLabel.setTextColor(0xFFEAF2FF);
        root.addView(customLabel);
        customSize = new SeekBar(this);
        customSize.setMax(18);
        customSize.setProgress(Math.max(0, Math.min(18, Math.round(prefs.getFloat("overlay_custom_sp", 12f) - 8f))));
        customSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float sp = 8f + progress;
                customLabel.setText("Tamaño personalizado: " + Math.round(sp) + " sp");
                if ("custom".equals(prefs.getString("overlay_size", "medium"))) {
                    prefs.edit().putFloat("overlay_custom_sp", sp).apply();
                    updatePreview(sp);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        root.addView(customSize);

        root.addView(section("VISTA PREVIA"));
        preview = new TextView(this);
        preview.setText("FPS 60\nRAM 4.2 GB\nCPU 35%");
        preview.setTextColor(Color.WHITE);
        preview.setGravity(Gravity.CENTER_VERTICAL);
        preview.setBackgroundColor(0xE6162438);
        preview.setPadding(16, 14, 16, 14);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        previewParams.setMargins(0, 8, 0, 12);
        root.addView(preview, previewParams);

        TextView position = new TextView(this);
        position.setText("POSICIÓN\nPuedes mover la superposición arrastrándola directamente por la pantalla. La posición se guarda al soltarla.");
        position.setTextColor(0xFF9FB4CE);
        position.setPadding(0, 8, 0, 12);
        root.addView(position);

        root.addView(section("MÉTRICAS VISIBLES"));
        addToggle(root, "show_fps", "FPS del juego", true);
        addToggle(root, "show_root_mode", "Indicador ROOT / SIN ROOT", true);
        addToggle(root, "show_ram", "Uso de RAM", true);
        addToggle(root, "show_cpu", "Uso de CPU", true);
        addToggle(root, "show_cpu_frequency", "Frecuencia de CPU", false);
        addToggle(root, "show_gpu", "Uso / frecuencia de GPU", true);
        addToggle(root, "show_temperature", "Temperatura del dispositivo", false);

        Button done = new Button(this);
        done.setText("LISTO");
        done.setOnClickListener(v -> finish());
        root.addView(done);
        scroll.addView(root);
        setContentView(scroll);
        String current = prefs.getString("overlay_size", "medium");
        customSize.setEnabled("custom".equals(current));
        for (int i = 0; i < sizes.getChildCount(); i++) {
            RadioButton b = (RadioButton) sizes.getChildAt(i);
            if (current.equals(b.getTag())) b.setChecked(true);
        }
        float sp = sizeFor(current);
        updatePreview(sp);
        customLabel.setText("Tamaño personalizado: " + Math.round(prefs.getFloat("overlay_custom_sp", 12f)) + " sp");
    }

    private void addSize(String label, String value) {
        RadioButton b = new RadioButton(this);
        b.setText(label);
        b.setTextColor(0xFFEAF2FF);
        b.setTag(value);
        b.setButtonTintList(ColorStateList.valueOf(0xFF63A8FF));
        sizes.addView(b);
        b.setOnClickListener(v -> {
            prefs.edit().putString("overlay_size", value).apply();
            customSize.setEnabled("custom".equals(value));
            updatePreview(sizeFor(value));
        });
    }

    private float sizeFor(String value) {
        if ("small".equals(value)) return 10f;
        if ("large".equals(value)) return 15f;
        if ("custom".equals(value)) return prefs.getFloat("overlay_custom_sp", 12f);
        return 12f;
    }

    private void updatePreview(float sp) {
        if (preview != null) preview.setTextSize(sp);
    }

    private TextView section(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextColor(Color.WHITE);
        v.setTextSize(16);
        v.setPadding(0, 18, 0, 6);
        return v;
    }

    private void addToggle(LinearLayout root, String key, String label, boolean defaultValue) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setTextColor(0xFFEAF2FF);
        c.setButtonTintList(ColorStateList.valueOf(0xFF63A8FF));
        c.setChecked(prefs.getBoolean(key, defaultValue));
        c.setOnCheckedChangeListener((button, checked) -> prefs.edit().putBoolean(key, checked).apply());
        root.addView(c);
    }
}