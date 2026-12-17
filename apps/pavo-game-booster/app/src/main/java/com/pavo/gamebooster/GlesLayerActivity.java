package com.pavo.gamebooster;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.AdapterView;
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

public class GlesLayerActivity extends LocalizedActivity {
    private static final String PREFS = "pavo_gles_layer";
    private static final String PROFILE_PREFS = "pavo_gles_profiles";
    private static final String[] KEYS = {
            "enable_gpu_debug_layers", "gpu_debug_app",
            "gpu_debug_layers_gles", "gpu_debug_layer_app"
    };
    private Spinner games;
    private Spinner textureScale;
    private TextView status;
    private final List<String> packages = new ArrayList<>();
    private volatile boolean busy;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText(tr("CAPA GLES NATIVA · ROOT"));
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(21);
        root.addView(title);

        TextView info = new TextView(this);
        info.setText(tr("Capa experimental para Android 10/API 29+. Requiere Root y que Android autorice capas externas para el juego: que sea depurable, incluya el opt-in del manifiesto o se ejecute en userdebug/eng. Root por sí solo no habilita juegos comerciales en una ROM user. Las escalas 75%/50%/25% solo procesan llamadas glTexImage2D/glTexSubImage2D RGB/RGBA sin comprimir en GLES 2.0; no cubre todos los caminos de carga de texturas y puede causar incompatibilidades o pérdida de calidad. Cierra por completo el juego anterior antes de cambiar el perfil y reinicia el nuevo después de activarlo. Los perfiles se guardan por aplicación, pero solo puede haber un juego activo a la vez porque los ajustes del cargador son globales."));
        info.setTextColor(0xFFEAF2FF);
        info.setPadding(0, 12, 0, 12);
        root.addView(info);

        Button diagnostics = new Button(this);
        diagnostics.setText(tr("ABRIR DIAGNÓSTICO DE GPU Y FORMATOS"));
        diagnostics.setOnClickListener(v -> startActivity(new Intent(this, OpenGlDiagnosticsActivity.class)));
        root.addView(diagnostics);

        games = new Spinner(this);
        root.addView(games);

        TextView scaleLabel = new TextView(this);
        scaleLabel.setText(tr("ESCALA EXPERIMENTAL DE TEXTURAS"));
        scaleLabel.setTextColor(0xFFEAF2FF);
        scaleLabel.setPadding(0, 14, 0, 4);
        root.addView(scaleLabel);

        textureScale = new Spinner(this);
        String[] scales = {"100% · sin cambios", "75% · reducir texturas", "50% · reducir texturas", "25% · reducción extrema"};
        textureScale.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, scales));
        root.addView(textureScale);

        Button saveProfile = new Button(this);
        saveProfile.setText(tr("GUARDAR PERFIL DE TEXTURAS PARA ESTE JUEGO"));
        saveProfile.setOnClickListener(v -> saveSelectedProfile());
        root.addView(saveProfile);

        Button compatibility = new Button(this);
        compatibility.setText(tr("VERIFICAR COMPATIBILIDAD DEL JUEGO"));
        compatibility.setOnClickListener(v -> checkCompatibility());
        root.addView(compatibility);

        Button enable = new Button(this);
        enable.setText(tr("CONFIGURAR CAPA PARA ESTE JUEGO"));
        enable.setOnClickListener(v -> enableLayer());
        root.addView(enable);

        Button launch = new Button(this);
        launch.setText(tr("ABRIR JUEGO SELECCIONADO"));
        launch.setOnClickListener(v -> launchSelected());
        root.addView(launch);

        Button disable = new Button(this);
        disable.setText(tr("DESACTIVAR Y RESTAURAR AJUSTES"));
        disable.setOnClickListener(v -> disableLayer());
        root.addView(disable);

        Button logs = new Button(this);
        logs.setText(tr("VER LOGCAT DE LA CAPA PAVOGLES"));
        logs.setOnClickListener(v -> readLayerLogs());
        root.addView(logs);

        status = new TextView(this);
        status.setTextColor(0xFFEAF2FF);
        status.setTextSize(14);
        status.setPadding(0, 16, 0, 16);
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        loadGames();
        games.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, android.view.View view,
                                                 int position, long id) {
                loadSelectedProfile();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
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

    private String profileKey(String packageName) {
        return "texture_scale_" + packageName;
    }

    private void loadSelectedProfile() {
        String target = selectedPackage();
        if (target == null) return;
        String saved = getSharedPreferences(PROFILE_PREFS, MODE_PRIVATE)
                .getString(profileKey(target), "1.00");
        int index = "0.75".equals(saved) ? 1 : ("0.50".equals(saved) ? 2 : ("0.25".equals(saved) ? 3 : 0));
        if (textureScale.getSelectedItemPosition() != index) textureScale.setSelection(index);
    }

    private void saveSelectedProfile() {
        String target = selectedPackage();
        if (target == null) {
            status.setText(tr("Selecciona primero un juego."));
            return;
        }
        String scale = textureScale.getSelectedItemPosition() == 1 ? "0.75"
                : (textureScale.getSelectedItemPosition() == 2 ? "0.50"
                : (textureScale.getSelectedItemPosition() == 3 ? "0.25" : "1.00"));
        boolean saved = getSharedPreferences(PROFILE_PREFS, MODE_PRIVATE).edit()
                .putString(profileKey(target), scale).commit();
        status.setText(saved
                ? "Perfil guardado para " + target + ": escala de texturas " + scale + ". Se aplicará al activar la capa."
                : "No se pudo guardar el perfil de este juego.");
    }

    private void checkCompatibility() {
        if (busy) return;
        final String target = selectedPackage();
        if (target == null) {
            status.setText(tr("Selecciona primero un juego o aplicación."));
            return;
        }
        busy = true;
        status.setText(tr("Comprobando API, Root, autorización del juego y bibliotecas…"));
        new Thread(() -> {
            try {
                boolean apiSupported = Build.VERSION.SDK_INT >= 29;
                boolean root = RootShell.isRootMode();
                boolean debuggable = false;
                boolean manifestOptIn = false;
                int targetSdk = 0;
                try {
                    ApplicationInfo info = getPackageManager().getApplicationInfo(
                            target, PackageManager.GET_META_DATA);
                    debuggable = (info.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
                    targetSdk = info.targetSdkVersion;
                    manifestOptIn = targetSdk >= 30 && info.metaData != null
                            && info.metaData.getBoolean("com.android.graphics.injectLayers.enable", false);
                } catch (PackageManager.NameNotFoundException ignored) {
                }
                boolean privilegedBuild = "userdebug".equals(Build.TYPE) || "eng".equals(Build.TYPE);
                boolean loaderAllowsTarget = debuggable || manifestOptIn || privilegedBuild;
                boolean packagedAbis = hasBothLayerAbis();
                StringBuilder report = new StringBuilder();
                report.append("COMPATIBILIDAD GLES · ").append(target).append("\n");
                report.append("Android API: ").append(Build.VERSION.SDK_INT)
                        .append(apiSupported ? " · compatible" : " · requiere API 29+").append("\n");
                report.append("Root: ").append(root ? "concedido" : "no disponible").append("\n");
                report.append("Build: ").append(Build.TYPE).append("\n");
                report.append("Target SDK: ").append(targetSdk).append("\n");
                report.append("Aplicación depurable: ").append(debuggable ? "sí" : "no").append("\n");
                report.append("Opt-in injectLayers: ").append(manifestOptIn ? "sí" : "no").append("\n");
                report.append("Bibliotecas ARMv7 + ARM64: ").append(packagedAbis ? "presentes" : "faltan").append("\n");
                report.append("Autorización LayerLoader: ").append(loaderAllowsTarget ? "sí" : "no").append("\\n\\n");
                boolean ready = apiSupported && root && packagedAbis && loaderAllowsTarget;
                report.append(ready
                        ? "La configuración puede intentarse. La carga real solo se confirma si aparece el registro Pavo GLES texture layer initialized al abrir el juego."
                        : "No se puede activar con las condiciones actuales. Root no sustituye el opt-in del juego en una ROM user.");
                showResult(report.toString());
            } finally {
                busy = false;
            }
        }, "PavoGlesCompatibility").start();
    }

    private void enableLayer() {
        if (busy) return;
        if (Build.VERSION.SDK_INT < 29) {
            status.setText(tr("No compatible: Android 10/API 29 o superior es obligatorio para GLES LayerLoader."));
            return;
        }
        final String target = selectedPackage();
        if (target == null) {
            status.setText(tr("Selecciona una aplicación ejecutable."));
            return;
        }
        final String scale = textureScale.getSelectedItemPosition() == 1 ? "0.75"
                : (textureScale.getSelectedItemPosition() == 2 ? "0.50"
                : (textureScale.getSelectedItemPosition() == 3 ? "0.25" : "1.00"));
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String active = prefs.getString("active_package", prefs.getString("pending_package", ""));
        final boolean switchingTarget = prefs.getBoolean("backup_valid", false) && !target.equals(active);
        busy = true;
        status.setText(tr("Comprobando compatibilidad y preparando una instalación transaccional…"));
        new Thread(() -> {
            try {
                if (!RootShell.isRootMode()) {
                    showResult("Activa primero el botón MODO ROOT DE PAVO en la pantalla principal. Esta sección no solicita permisos Root.");
                    return;
                }
                try {
                    ApplicationInfo targetInfo = getPackageManager().getApplicationInfo(target, PackageManager.GET_META_DATA);
                    boolean debuggable = (targetInfo.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
                    boolean manifestOptIn = targetInfo.targetSdkVersion >= 30 && targetInfo.metaData != null
                            && targetInfo.metaData.getBoolean("com.android.graphics.injectLayers.enable", false);
                    String buildType = RootShell.run("getprop ro.build.type", 3000);
                    boolean userdebug = buildType != null
                            && ("userdebug".equals(buildType.trim()) || "eng".equals(buildType.trim()));
                    if (!debuggable && !manifestOptIn && !userdebug) {
                        showResult("Android no autoriza cargar capas externas para este juego: no es depurable, no declara com.android.graphics.injectLayers.enable=true y el sistema no es userdebug/eng. Root por sí solo no garantiza la carga. No se modificó nada.");
                        return;
                    }
                } catch (PackageManager.NameNotFoundException error) {
                    showResult("No se pudo verificar el paquete seleccionado.");
                    return;
                }

                if (!hasBothLayerAbis()) {
                    showResult("El APK instalado no contiene las dos bibliotecas GLES ARM. Reinstala el APK universal generado por GitHub Actions.");
                    return;
                }
                if (switchingTarget) {
                    if (!restoreSystemSettings(prefs)) {
                        showResult("No se pudo restaurar la configuración global del juego anterior. Se conserva el respaldo y no se cambia de juego.");
                        return;
                    }
                    if (!prefs.edit().putString("pending_package", target).commit()) {
                        prefs.edit().clear().commit();
                        showResult("Se restauró el juego anterior, pero no se pudo registrar el cambio. Los ajustes globales quedaron restaurados y se limpió el estado local.");
                        return;
                    }
                }
                if (!prefs.getBoolean("backup_valid", false)) {
                    SharedPreferences.Editor backup = prefs.edit();
                    for (String key : KEYS) {
                        String old = RootShell.run("settings get global " + key, 5000);
                        if (old == null) {
                            showResult("No se pudo leer el ajuste global " + key + ". Se canceló antes de modificar el sistema.");
                            return;
                        }
                        backup.putString("old_" + key, old.trim());
                    }
                    String oldScale = RootShell.run("getprop debug.pavo.gles.texture_scale", 5000);
                    if (oldScale == null) {
                        showResult("No se pudo respaldar la propiedad de escala. Se canceló antes de modificar el sistema.");
                        return;
                    }
                    backup.putString("old_texture_scale", oldScale.trim());
                    backup.putBoolean("backup_valid", true);
                    backup.putString("pending_package", target);
                    if (!backup.commit()) {
                        showResult("No se pudo guardar el respaldo en el almacenamiento de Pavo. No se modificó la configuración.");
                        return;
                    }
                }

                String configure = "settings put global enable_gpu_debug_layers 1"
                        + " && settings put global gpu_debug_app " + quote(target)
                        + " && settings put global gpu_debug_layers_gles " + quote("libGLES_pavo.so")
                        + " && settings put global gpu_debug_layer_app " + quote(getPackageName())
                        + " && setprop debug.pavo.gles.texture_scale " + quote(scale)
                        + " && test \"$(settings get global enable_gpu_debug_layers)\" = 1"
                        + " && test \"$(settings get global gpu_debug_app)\" = " + quote(target)
                        + " && test \"$(settings get global gpu_debug_layers_gles)\" = libGLES_pavo.so"
                        + " && test \"$(settings get global gpu_debug_layer_app)\" = " + quote(getPackageName())
                        + " && test \"$(getprop debug.pavo.gles.texture_scale)\" = " + quote(scale);
                String result = RootShell.run(configure, 12000);
                if (result == null) {
                    boolean restored = restoreSystemSettings(prefs);
                    if (restored) {
                        prefs.edit().clear().commit();
                    }
                    showResult(restored
                            ? "Falló la activación o la verificación. Se revirtieron los ajustes originales."
                            : "Falló la activación y la reversión automática no pudo completarse. El respaldo permanece guardado: pulsa DESACTIVAR Y RESTAURAR AJUSTES para reintentar.");
                    return;
                }
                if (!prefs.edit().putString("active_package", target).putString("active_scale", scale).remove("pending_package").commit()) {
                    boolean restored = restoreSystemSettings(prefs);
                    if (restored) {
                        prefs.edit().clear().commit();
                    }
                    showResult(restored
                            ? "No se pudo guardar el estado de la instalación. Se revirtieron los ajustes."
                            : "No se pudo guardar el estado y tampoco completar la reversión. El respaldo sigue disponible.");
                    return;
                }
                getSharedPreferences(PROFILE_PREFS, MODE_PRIVATE).edit()
                        .putString(profileKey(target), scale).apply();
                showResult("Ajustes verificados para " + target + ". Escala: " + scale
                        + ". El perfil por juego quedó guardado y la configuración global quedó escrita, pero eso no demuestra que Android haya cargado la capa dentro del juego. Cierra el juego completamente y vuelve a abrirlo; después comprueba Logcat con la etiqueta PavoGLES.");
            } finally {
                busy = false;
            }
        }, "PavoGlesLayerSetup").start();
    }

    private boolean restoreSystemSettings(SharedPreferences prefs) {
        StringBuilder command = new StringBuilder();
        for (String key : KEYS) {
            String old = prefs.getString("old_" + key, "null");
            if (command.length() > 0) command.append(" && ");
            if (old == null || old.trim().isEmpty() || "null".equals(old.trim())) {
                command.append("settings delete global ").append(key);
            } else {
                command.append("settings put global ").append(key).append(" ").append(quote(old.trim()));
            }
        }
        String oldScale = prefs.getString("old_texture_scale", "");
        command.append(" && setprop debug.pavo.gles.texture_scale ")
                .append(quote(oldScale == null ? "" : oldScale.trim()));
        for (String key : KEYS) {
            command.append(" && test \"$(settings get global ").append(key).append(")\" = ")
                    .append(quote(normalizeNull(prefs.getString("old_" + key, "null"))));
        }
        command.append(" && test \"$(getprop debug.pavo.gles.texture_scale)\" = ")
                .append(quote(oldScale == null ? "" : oldScale.trim()));
        return RootShell.run(command.toString(), 12000) != null;
    }

    private static String normalizeNull(String value) {
        return value == null || value.trim().isEmpty() ? "null" : value.trim();
    }

    private void disableLayer() {
        if (busy) return;
        busy = true;
        status.setText(tr("Restaurando y verificando los ajustes globales anteriores…"));
        new Thread(() -> {
            try {
                if (!RootShell.isRootMode()) {
                    showResult("Activa primero el botón MODO ROOT DE PAVO en la pantalla principal. Esta sección no solicita permisos Root.");
                    return;
                }
                SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                if (!prefs.getBoolean("backup_valid", false)) {
                    showResult("No hay una configuración anterior guardada para restaurar.");
                    return;
                }
                if (!restoreSystemSettings(prefs)) {
                    showResult("No se pudo confirmar la restauración. El respaldo se conserva para reintentar.");
                    return;
                }
                prefs.edit().clear().commit();
                showResult("Ajustes globales anteriores restaurados y verificados. Reinicia el juego para descartar cualquier capa ya cargada en memoria.");
            } finally {
                busy = false;
            }
        }, "PavoGlesLayerRestore").start();
    }

    private boolean hasBothLayerAbis() {
        try (java.util.zip.ZipFile apk = new java.util.zip.ZipFile(getPackageCodePath())) {
            return apk.getEntry("lib/armeabi-v7a/libGLES_pavo.so") != null
                    && apk.getEntry("lib/arm64-v8a/libGLES_pavo.so") != null;
        } catch (Exception error) {
            return false;
        }
    }

    private void readLayerLogs() {
        if (busy) return;
        busy = true;
        status.setText(tr("Leyendo los registros PavoGLES…"));
        new Thread(() -> {
            try {
                if (!RootShell.isRootMode()) {
                    showResult("Activa primero el botón MODO ROOT DE PAVO en la pantalla principal. Esta sección no solicita permisos Root.");
                    return;
                }
                String logs = RootShell.run("logcat -d -v threadtime -s PavoGLES:I", 10000);
                if (logs == null) {
                    showResult("No se pudo consultar Logcat. Comprueba el permiso Root.");
                    return;
                }
                if (logs.trim().isEmpty()) {
                    showResult("No hay registros PavoGLES. Cierra el juego completamente, vuelve a abrirlo y consulta otra vez. La ausencia de registros no permite distinguir por sí sola entre juego sin GLES, cargador bloqueado o capa no encontrada.");
                    return;
                }
                StringBuilder report = new StringBuilder();
                report.append("REGISTROS PAVOGLES\n");
                report.append("La línea 'Pavo GLES texture layer initialized' confirma que el cargador entró en la capa. Las líneas glTex* muestran llamadas observadas; no garantizan una mejora de rendimiento.\n\n");
                String[] lines = logs.split("\\r?\\n");
                int start = Math.max(0, lines.length - 80);
                for (int i = start; i < lines.length; i++) report.append(lines[i]).append('\n');
                showResult(report.toString());
            } finally {
                busy = false;
            }
        }, "PavoGlesLayerLogs").start();
    }

    private void launchSelected() {
        String target = selectedPackage();
        if (target == null) return;
        Intent launch = getPackageManager().getLaunchIntentForPackage(target);
        if (launch != null) startActivity(launch);
    }

    private void showStatus() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String active = prefs.getString("active_package", "");
        String pending = prefs.getString("pending_package", "");
        String target = pending.isEmpty() ? active : pending;
        status.setText("Biblioteca nativa empaquetada para ARMv7 y ARM64; paquete de búsqueda: " + getPackageName()
                + "\nAndroid actual: API " + Build.VERSION.SDK_INT
                + "\nEstado guardado: " + (prefs.getBoolean("backup_valid", false)
                ? "configuración pendiente de restaurar · " + (target.isEmpty() ? "paquete no confirmado" : target)
                : "sin cambios globales activos")
                + "\nLa confirmación de ajustes no equivale a confirmar la carga real dentro del juego.");
    }

    private void showResult(String message) {
        runOnUiThread(() -> status.setText(message));
    }

    private static String quote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
