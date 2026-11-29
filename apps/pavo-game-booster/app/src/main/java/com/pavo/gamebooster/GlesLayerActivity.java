package com.pavo.gamebooster;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class GlesLayerActivity extends Activity {
    private static final String PREFS = "pavo_gles_layer";
    private static final String[] KEYS = {
            "enable_gpu_debug_layers", "gpu_debug_app",
            "gpu_debug_layers_gles", "gpu_debug_layer_app"
    };
    private Spinner games;
    private Spinner textureScale;
    private TextView status;
    private final List<String> packages = new ArrayList<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText("CAPA GLES NATIVA · ROOT");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(21);
        root.addView(title);

        TextView info = new TextView(this);
        info.setText("Instala la capa Pavo para un juego. Android 10+ (API 29), Root y GLES 2.0. La escala 75%/50% es experimental: solo RGB/RGBA sin comprimir, datos de CPU y GLES 2.0. Deja 100% si priorizas compatibilidad.");
        info.setTextColor(0xFFEAF2FF);
        info.setPadding(0, 12, 0, 12);
        root.addView(info);

        games = new Spinner(this);
        root.addView(games);

        TextView scaleLabel = new TextView(this);
        scaleLabel.setText("ESCALA EXPERIMENTAL DE TEXTURAS RGB/RGBA (SOLO GLES 2.0)");
        scaleLabel.setTextColor(0xFFEAF2FF);
        scaleLabel.setPadding(0, 14, 0, 4);
        root.addView(scaleLabel);

        textureScale = new Spinner(this);
        String[] scales = {"100% · sin cambios", "75% · reducir texturas", "50% · reducir texturas"};
        textureScale.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, scales));
        root.addView(textureScale);

        Button enable = new Button(this);
        enable.setText("INSTALAR Y ACTIVAR PARA ESTE JUEGO");
        enable.setOnClickListener(v -> enableLayer());
        root.addView(enable);

        Button launch = new Button(this);
        launch.setText("ABRIR JUEGO SELECCIONADO");
        launch.setOnClickListener(v -> launchSelected());
        root.addView(launch);

        Button disable = new Button(this);
        disable.setText("DESACTIVAR CAPA Y RESTAURAR AJUSTES");
        disable.setOnClickListener(v -> disableLayer());
        root.addView(disable);

        status = new TextView(this);
        status.setTextColor(0xFFEAF2FF);
        status.setTextSize(14);
        status.setPadding(0, 16, 0, 16);
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        loadGames();
        showStatus();
    }

    private void loadGames() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        Collections.sort(apps, new Comparator<ApplicationInfo>() {
            @Override public int compare(ApplicationInfo a, ApplicationInfo b) {
                return pm.getApplicationLabel(a).toString().compareToIgnoreCase(pm.getApplicationLabel(b).toString());
            }
        });
        List<String> labels = new ArrayList<>();
        for (ApplicationInfo app : apps) {
            if (getPackageName().equals(app.packageName)) continue;
            if (pm.getLaunchIntentForPackage(app.packageName) == null) continue;
            packages.add(app.packageName);
            labels.add(pm.getApplicationLabel(app).toString() + " · " + app.packageName);
        }
        if (labels.isEmpty()) labels.add("No se encontraron aplicaciones ejecutables");
        games.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
    }

    private String selectedPackage() {
        int position = games.getSelectedItemPosition();
        return position >= 0 && position < packages.size() ? packages.get(position) : null;
    }

    private void enableLayer() {
        if (Build.VERSION.SDK_INT < 29) {
            status.setText("No compatible: Android 10/API 29 o superior es obligatorio para GLES LayerLoader.");
            return;
        }
        final String target = selectedPackage();
        if (target == null) {
            status.setText("Selecciona una aplicación ejecutable.");
            return;
        }
        final String scale = textureScale.getSelectedItemPosition() == 1 ? "0.75"
                : (textureScale.getSelectedItemPosition() == 2 ? "0.50" : "1.00");
        status.setText("Instalando capa y guardando los ajustes gráficos anteriores…");
        new Thread(() -> {
            if (!RootShell.isAvailable()) {
                runOnUiThread(() -> status.setText("Root no está disponible o fue denegado."));
                return;
            }
            try {
                ApplicationInfo targetInfo = getPackageManager().getApplicationInfo(target, PackageManager.GET_META_DATA);
                boolean debuggable = (targetInfo.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
                boolean manifestOptIn = targetInfo.metaData != null
                        && targetInfo.metaData.getBoolean("com.android.graphics.injectLayers.enable", false);
                String buildType = RootShell.run("getprop ro.build.type", 3000);
                boolean userdebug = buildType != null
                        && ("userdebug".equals(buildType.trim()) || "eng".equals(buildType.trim()));
                if (!debuggable && !manifestOptIn && !userdebug) {
                    runOnUiThread(() -> status.setText("Android no autoriza cargar capas externas para este juego: no es depurable, no declara com.android.graphics.injectLayers.enable=true y el sistema no es userdebug/eng. Tener Root por sí solo no garantiza la carga. No se modificó la configuración."));
                    return;
                }
            } catch (PackageManager.NameNotFoundException error) {
                runOnUiThread(() -> status.setText("No se pudo verificar el paquete seleccionado."));
                return;
            }
            String source = getApplicationInfo().nativeLibraryDir + "/libGLES_pavo.so";
            String destination = "/data/local/debug/gles/libGLES_pavo.so";
            String install = "mkdir -p /data/local/debug/gles && cp " + quote(source) + " " + destination
                    + " && chmod 0644 " + destination;
            String copied = RootShell.run(install, 20000);
            if (copied == null) {
                runOnUiThread(() -> status.setText("No se pudo copiar la biblioteca nativa. Revisa Root y el ABI del APK."));
                return;
            }

            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            SharedPreferences.Editor editor = prefs.edit();
            for (String key : KEYS) {
                if (!prefs.contains("old_" + key)) {
                    String old = RootShell.run("settings get global " + key, 5000);
                    editor.putString("old_" + key, old == null ? "null" : old.trim());
                }
            }
            if (!prefs.contains("old_texture_scale")) {
                String oldScale = RootShell.run("getprop debug.pavo.gles.texture_scale", 5000);
                editor.putString("old_texture_scale", oldScale == null ? "" : oldScale.trim());
            }
            editor.putBoolean("backup_valid", true);
            editor.apply();

            String configure = "settings put global enable_gpu_debug_layers 1"
                    + " && settings put global gpu_debug_app " + target
                    + " && settings put global gpu_debug_layers_gles libGLES_pavo.so"
                    + " && settings put global gpu_debug_layer_app " + getPackageName()
                    + " && setprop debug.pavo.gles.texture_scale " + scale;
            String result = RootShell.run(configure, 10000);
            runOnUiThread(() -> status.setText(result == null
                    ? "La biblioteca se instaló, pero no se pudieron activar los ajustes de capa."
                    : "Capa instalada para " + target + ". Escala elegida: " + scale
                    + ". Solo reduce subidas de textura RGB/RGBA sin comprimir en GLES 2.0; formatos comprimidos y GLES 3.x pasan intactos. Cierra y vuelve a abrir el juego."));
        }, "PavoGlesLayerSetup").start();
    }

    private void disableLayer() {
        status.setText("Restaurando los ajustes globales anteriores…");
        new Thread(() -> {
            if (!RootShell.isAvailable()) {
                runOnUiThread(() -> status.setText("Se necesita Root para restaurar los ajustes."));
                return;
            }
            SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            if (!prefs.getBoolean("backup_valid", false)) {
                runOnUiThread(() -> status.setText("No hay una configuración anterior guardada para restaurar."));
                return;
            }
            StringBuilder command = new StringBuilder();
            for (String key : KEYS) {
                if (command.length() > 0) command.append(" && ");
                String old = prefs.getString("old_" + key, "null");
                if (old == null || old.trim().isEmpty() || "null".equals(old.trim())) {
                    command.append("settings delete global ").append(key);
                } else {
                    command.append("settings put global ").append(key).append(" ").append(quote(old.trim()));
                }
            }
            String oldScale = prefs.getString("old_texture_scale", "");
            if (command.length() > 0) command.append(" && ");
            command.append("setprop debug.pavo.gles.texture_scale ")
                    .append(oldScale == null || oldScale.trim().isEmpty() ? "1.0" : quote(oldScale.trim()));
            String result = RootShell.run(command.toString(), 10000);
            if (result != null) {
                prefs.edit().clear().apply();
                RootShell.run("rm -f /data/local/debug/gles/libGLES_pavo.so", 5000);
            }
            runOnUiThread(() -> status.setText(result == null
                    ? "No se pudo restaurar todo. El respaldo se conserva para reintentar."
                    : "Ajustes anteriores restaurados y biblioteca retirada."));
        }, "PavoGlesLayerRestore").start();
    }

    private void launchSelected() {
        String target = selectedPackage();
        if (target == null) return;
        Intent launch = getPackageManager().getLaunchIntentForPackage(target);
        if (launch != null) startActivity(launch);
    }

    private void showStatus() {
        status.setText("Capa nativa incluida: " + (getApplicationInfo().nativeLibraryDir)
                + "/libGLES_pavo.so\nAndroid actual: API " + Build.VERSION.SDK_INT
                + "\nIntercepta glTexImage2D, glTexSubImage2D y glCompressedTexImage2D. La escala opcional solo procesa RGB/RGBA sin comprimir en GLES2; comprimidas, GLES3 y PBO pasan intactos.");
    }

    private static String quote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
