package com.pavo.gamebooster;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class GameGraphicsActivity extends LocalizedActivity {
    private Spinner games;
    private Spinner fps;
    private SeekBar scale;
    private TextView scaleLabel;
    private TextView status;
    private final List<ApplicationInfo> gameApps = new ArrayList<>();
    private android.content.SharedPreferences backups;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        backups = getSharedPreferences("game_graphics_backups", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20,20,20,20);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText(tr("PERFILES GRÁFICOS POR JUEGO"));
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(22);
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(0xFFEAF2FF);
        status.setPadding(0,12,0,12);
        root.addView(status);

        TextView gameLabel = new TextView(this);
        gameLabel.setText(tr("Juego o aplicación"));
        gameLabel.setTextColor(0xFFFFFFFF);
        root.addView(gameLabel);
        games = new Spinner(this);
        root.addView(games);

        TextView scaleTitle = new TextView(this);
        scaleTitle.setText(tr("Resolución interna del juego (escala de renderizado)"));
        scaleTitle.setTextColor(0xFFFFFFFF);
        root.addView(scaleTitle);
        scaleLabel = new TextView(this);
        scaleLabel.setTextColor(0xFFFFD18A);
        root.addView(scaleLabel);
        scale = new SeekBar(this);
        scale.setMax(30);
        scale.setProgress(10);
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar,int value,boolean user) {
                int percent = 70 + value;
                scaleLabel.setText(percent + "% · " + tr("menor escala = menor carga GPU y nitidez"));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        root.addView(scale);

        TextView fpsLabel = new TextView(this);
        fpsLabel.setText(tr("Límite de FPS (intervención Android 13+)"));
        fpsLabel.setTextColor(0xFFFFFFFF);
        root.addView(fpsLabel);
        fps = new Spinner(this);
        String[] rates = {"30","40","45","60","90","120"};
        fps.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,rates));
        fps.setSelection(3);
        root.addView(fps);

        addButton(root,tr("APLICAR · RENDIMIENTO"),v -> applyProfile("performance"));
        addButton(root,tr("APLICAR · AHORRO DE BATERÍA"),v -> applyProfile("battery"));
        addButton(root,tr("RESTAURAR PERFIL ANTERIOR"),v -> restoreProfile());

        TextView note = new TextView(this);
        note.setText("\n" + tr("Esta sección usa las intervenciones oficiales Android Game Mode: reducción del búfer de renderizado por juego y limitación de FPS cuando el dispositivo lo admite. Requiere Root en esta versión. Está disponible solo en determinados equipos Android 12 y, de forma más amplia, Android 13+. Reinicia el juego para que se aplique la escala. No modifica texturas, shaders ni el controlador OpenGL."));
        note.setTextColor(0xFFFFD18A);
        root.addView(note);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        loadGames();
        if (Build.VERSION.SDK_INT < 31) {
            status.setText(tr("Este dispositivo usa Android ") + Build.VERSION.SDK_INT +
                    tr(". Las intervenciones Game Mode requieren Android 12 o posterior; no se aplicarán."));
        } else {
            status.setText(tr("Android ") + Build.VERSION.SDK_INT +
                    tr(". La disponibilidad depende del fabricante, del juego y de las intervenciones del sistema."));
        }
    }

    private void addButton(LinearLayout root,String text,View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(tr(text));
        button.setOnClickListener(listener);
        root.addView(button);
    }

    private void loadGames() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> installed = pm.getInstalledApplications(0);
        for (ApplicationInfo app : installed) {
            if (app.packageName.equals(getPackageName())) continue;
            if (pm.getLaunchIntentForPackage(app.packageName) != null) gameApps.add(app);
        }
        Collections.sort(gameApps,new Comparator<ApplicationInfo>() {
            @Override public int compare(ApplicationInfo a,ApplicationInfo b) {
                return String.valueOf(a.loadLabel(pm)).compareToIgnoreCase(String.valueOf(b.loadLabel(pm)));
            }
        });
        List<String> labels = new ArrayList<>();
        for (ApplicationInfo app : gameApps) {
            labels.add(String.valueOf(app.loadLabel(pm)) + " · " + app.packageName);
        }
        games.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,labels));
    }

    private String selectedPackage() {
        int position = games.getSelectedItemPosition();
        if (position < 0 || position >= gameApps.size()) return null;
        String pkg = gameApps.get(position).packageName;
        return pkg.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+") ? pkg : null;
    }

    private void applyProfile(String mode) {
        if (Build.VERSION.SDK_INT < 31) {
            status.setText(tr("No compatible: Android 12+ es necesario para Game Mode."));
            return;
        }
        String pkg = selectedPackage();
        if (pkg == null) {
            status.setText(tr("No hay un juego seleccionado."));
            return;
        }
        int percent = 70 + scale.getProgress();
        double factor = percent / 100.0;
        int selectedFps = Integer.parseInt(fps.getSelectedItem().toString());
        String config = String.format(Locale.US,
                "mode=2,downscaleFactor=%.2f,fps=%d:mode=3,downscaleFactor=%.2f,fps=30",
                factor,selectedFps,factor);
        status.setText(tr("Guardando perfil para ") + pkg + "…");
        new Thread(() -> {
            String old = RootShell.run("device_config get game_overlay " + pkg,5000);
            if (old == null) {
                runOnUiThread(() -> status.setText(tr("No se pudo leer la configuración del sistema. Hace falta Root autorizado.")));
                return;
            }
            if (!backups.contains(pkg)) {
                backups.edit().putString(pkg,old.trim()).apply();
            }
            String write = RootShell.run("device_config put game_overlay " + pkg + " '" + config + "'",7000);
            String activate = write == null ? null : RootShell.run("cmd game mode " + mode + " " + pkg,7000);
            runOnUiThread(() -> {
                if (write == null) {
                    status.setText(tr("El sistema rechazó la configuración Game Mode. No se confirmó ningún cambio."));
                } else if (activate == null) {
                    status.setText(tr("Se guardó la intervención de escala/FPS, pero el dispositivo no aceptó cambiar al modo ") + mode + tr(". Comprueba la compatibilidad del fabricante."));
                } else {
                    status.setText(tr("Perfil enviado para ") + pkg + tr(": escala ") + percent +
                            tr("% y FPS rendimiento ") + selectedFps + tr(". Cierra y vuelve a abrir el juego. No todos los fabricantes aplican estas intervenciones."));
                }
            });
        },"PavoGameGraphics").start();
    }

    private void restoreProfile() {
        String pkg = selectedPackage();
        if (pkg == null || !backups.contains(pkg)) {
            status.setText(tr("No hay un respaldo de perfil para este juego."));
            return;
        }
        String old = backups.getString(pkg,"null");
        String command = "null".equals(old) || old.isEmpty()
                ? "device_config delete game_overlay " + pkg
                : "device_config put game_overlay " + pkg + " '" + old.replace("'","") + "'";
        status.setText(tr("Restaurando perfil anterior…"));
        new Thread(() -> {
            String result = RootShell.run(command + " && cmd game mode standard " + pkg,7000);
            runOnUiThread(() -> {
                if (result == null) status.setText(tr("No se pudo confirmar la restauración. El respaldo se conserva."));
                else {
                    backups.edit().remove(pkg).apply();
                    status.setText(tr("Perfil anterior restaurado para ") + pkg + ".");
                }
            });
        },"PavoGameGraphicsRestore").start();
    }
}
