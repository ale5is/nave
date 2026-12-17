package com.pavo.gamebooster;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DisplayTuningActivity extends LocalizedActivity {
    private EditText width, height, density;
    private TextView info, status;
    private Button backButton;
    private android.content.SharedPreferences prefs, backup;
    private final android.os.Handler safetyHandler = new android.os.Handler();
    private final Runnable rollbackTask = () -> {
        // A saved manual backup is not necessarily an unconfirmed change.
        // Only the explicit pending flag authorizes the timed rollback.
        if (backup.getBoolean("saved", false) && backup.getBoolean("pending_confirmation", false)) {
            status.setText(tr("Tiempo agotado: restaurando automáticamente la pantalla…"));
            restore();
        }
    };
    private int baseWidth, baseHeight, baseDensity;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("display_profiles", MODE_PRIVATE);
        backup = getSharedPreferences("display_backup", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(22,22,22,22);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText(tr("PANTALLA · RESOLUCIÓN Y DPI"));
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(22);
        title.setPadding(0,0,0,8);
        root.addView(title);

        info = text(15);
        info.setPadding(0,12,0,12);
        root.addView(info);
        status = text(14);
        status.setTextColor(0xFFFFD18A);
        status.setPadding(0,4,0,12);
        root.addView(status);

        TextView accessHint = text(12);
        accessHint.setText(AdbCompat.isSupported()
                ? tr("El acceso ADB se configura únicamente desde el botón de conexión del menú principal de Pavo. Esta pantalla solo administra resolución y DPI. Si Android reinicia Depuración inalámbrica, vuelve al menú principal y reconecta con el puerto actual.")
                : Build.VERSION.SDK_INT >= 24
                    ? tr("Pavo intenta primero ADB local por 127.0.0.1 (Depuración USB o inalámbrica). Si el fabricante no expone ese servicio, usa Shizuku como alternativa. La conexión se comprueba al consultar o aplicar los cambios.")
                    : tr("Pavo intenta ADB local por 127.0.0.1 usando la depuración USB disponible. Si el firmware no expone el puerto ADB local, Android 5/6 requiere Root o la alternativa de Accesibilidad."));
        accessHint.setPadding(0,0,0,12);
        root.addView(accessHint);

        TextView profilesTitle = text(17);
        profilesTitle.setText(tr("PERFILES ADAPTADOS A TU PANTALLA"));
        root.addView(profilesTitle);
        TextView profilesHint = text(13);
        profilesHint.setText(tr("Los perfiles mantienen la orientación y proporción de tu pantalla. Solo rellenan los campos; tú decides cuándo aplicar."));
        root.addView(profilesHint);

        LinearLayout profiles = new LinearLayout(this);
        profiles.setOrientation(LinearLayout.HORIZONTAL);
        addProfileButton(profiles, "100%", 100);
        addProfileButton(profiles, "90%", 90);
        addProfileButton(profiles, "80%", 80);
        root.addView(profiles);
        LinearLayout profiles2 = new LinearLayout(this);
        profiles2.setOrientation(LinearLayout.HORIZONTAL);
        addProfileButton(profiles2, "75%", 75);
        addProfileButton(profiles2, "67%", 67);
        addProfileButton(profiles2, "50%", 50);
        root.addView(profiles2);

        TextView custom = text(17);
        custom.setText(tr("CONFIGURACIÓN PERSONALIZADA"));
        custom.setPadding(0,18,0,4);
        root.addView(custom);
        width = field(tr("Ancho (px)"));
        height = field(tr("Alto (px)"));
        density = field(tr("Densidad (DPI)"));
        root.addView(width); root.addView(height); root.addView(density);

        addButton(root,tr("APLICAR RESOLUCIÓN + DPI"),v -> apply());
        addButton(root,tr("APLICAR SOLO RESOLUCIÓN"),v -> applySize());
        addButton(root,tr("APLICAR SOLO DPI"),v -> applyDensity());
        addButton(root,tr("CONFIRMAR CAMBIO"),v -> confirmChange());
        addButton(root,tr("VOLVER A RESOLUCIÓN FÍSICA"),v -> resetPhysical());
        backButton = new Button(this);
        backButton.setText(tr("VOLVER"));
        // Returning is allowed by default. Keep it locked only while a display
        // change is awaiting confirmation or its safety rollback is running.
        backButton.setEnabled(!backup.getBoolean("pending_confirmation", false));
        backButton.setOnClickListener(v -> returnToPavo());
        root.addView(backButton);

        TextView note = text(13);
        note.setText("\n" + tr("En Android 5–10 Pavo prueba primero ADB local (127.0.0.1); activa Depuración USB o inalámbrica según las opciones del fabricante. Si no hay un servicio ADB local utilizable, Android 7–10 puede recurrir a Shizuku; Android 5/6 requiere Root o Accesibilidad. En Android 11+ se usa el ADB inalámbrico integrado de Pavo. Después de cada cambio tienes 20 segundos para confirmarlo; si no lo haces, Pavo intentará restaurar automáticamente los valores anteriores. No reinicies ni fuerces el cierre de Pavo durante esos 20 segundos: si Android mata el proceso o el dispositivo se reinicia antes de la reversión, no se puede garantizar que el ajuste temporal se restaure. Un cambio confirmado puede persistir tras reiniciar. La conexión ADB/Shizuku permanece activa mientras Pavo esté abierto y solo se desconecta automáticamente al salir de la aplicación si el monitor flotante está apagado."));
        note.setTextColor(0xFFFFD18A);
        note.setPadding(0,14,0,0);
        root.addView(note);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        loadBaseline();
    }

    private String runDisplayCommand(String command, long timeoutMs) {
        if (RootShell.isRootMode()) return RootShell.run(command, timeoutMs);
        return ShizukuCommandClient.execute(command, timeoutMs);
    }

    private TextView text(int size) {
        TextView t = new TextView(this);
        t.setTextColor(0xFFEAF2FF);
        t.setTextSize(size);
        return t;
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextColor(0xFFFFFFFF);
        e.setHintTextColor(0xFF9AAAC0);
        e.setHint(hint);
        e.setInputType(2);
        return e;
    }

    private interface Click { void run(android.view.View v); }
    private void addButton(LinearLayout root,String label,Click click) {
        Button b = new Button(this);
        b.setText(tr(label));
        b.setOnClickListener(click::run);
        root.addView(b);
    }

    private void addProfileButton(LinearLayout row, String label, int percent) {
        Button b = new Button(this);
        b.setText(tr(label));
        b.setTextSize(12);
        b.setOnClickListener(v -> setProfile(percent));
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void loadBaseline() {
        // The initial wm query uses the embedded ADB socket on Android 11+.
        // Never execute it from onCreate/the UI thread: Android rejects network
        // I/O there, and the ADB bridge may mistake that exception for a dead
        // transport and close the shared wireless session.
        new Thread(() -> {
            DisplayMetrics dm = new DisplayMetrics();
            Display display = ((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay();
            display.getRealMetrics(dm);

            // Prefer the panel's physical display mode. getRealMetrics() can report
            // the active wm size override, so it must not become the physical base.
            int detectedWidth = 0;
            int detectedHeight = 0;
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                try {
                    long largestArea = 0;
                    for (Display.Mode mode : display.getSupportedModes()) {
                        long area = (long) mode.getPhysicalWidth() * mode.getPhysicalHeight();
                        if (area > largestArea) {
                            largestArea = area;
                            detectedWidth = mode.getPhysicalWidth();
                            detectedHeight = mode.getPhysicalHeight();
                        }
                    }
                } catch (Exception ignored) { }
            }

            // This shell request is intentionally performed on the worker thread.
            String wm = runDisplayCommand("wm size; wm density", 3000);
            if (wm == null) wm = RootShell.runShell("wm size; wm density", 3000);
            if (wm != null) {
                Matcher size = Pattern.compile("Physical size:\\s*([0-9]+)x([0-9]+)").matcher(wm);
                if (size.find()) {
                    detectedWidth = Integer.parseInt(size.group(1));
                    detectedHeight = Integer.parseInt(size.group(2));
                }
            }

            int detectedDensity = 0;
            if (wm != null) {
                Matcher densityMatch = Pattern.compile("Physical density:\\s*([0-9]+)").matcher(wm);
                if (densityMatch.find()) detectedDensity = Integer.parseInt(densityMatch.group(1));
            }
            if (detectedDensity <= 0) {
                String lcdDensity = RootShell.runShell("getprop ro.sf.lcd_density", 2000);
                try { detectedDensity = Integer.parseInt(lcdDensity == null ? "" : lcdDensity.trim()); }
                catch (Exception ignored) { }
            }

            if (detectedWidth <= 0 || detectedHeight <= 0) {
                detectedWidth = prefs.getInt("base_width", dm.widthPixels);
                detectedHeight = prefs.getInt("base_height", dm.heightPixels);
            }
            if (detectedDensity <= 0) {
                detectedDensity = prefs.getInt("base_density", dm.densityDpi);
            }

            final int finalWidth = detectedWidth;
            final int finalHeight = detectedHeight;
            final int finalDensity = detectedDensity;
            runOnUiThread(() -> {
                baseWidth = finalWidth;
                baseHeight = finalHeight;
                baseDensity = finalDensity;
                prefs.edit().putInt("base_width", baseWidth).putInt("base_height", baseHeight)
                        .putInt("base_density", baseDensity).apply();
                showCurrent();
            });
        }, "PavoDisplayBaseline").start();
    }

    private void setProfile(int percent) {
        int w = Math.max(320, (baseWidth * percent / 100) & ~1);
        int h = Math.max(320, (baseHeight * percent / 100) & ~1);
        int dpi = Math.max(80, Math.min(1000, Math.round(baseDensity * percent / 100f)));
        width.setText(String.valueOf(w));
        height.setText(String.valueOf(h));
        density.setText(String.valueOf(dpi));
        status.setText(tr("Perfil ") + percent + "%" + tr(" calculado desde ") + baseWidth + " × " + baseHeight + tr(". Revisa y aplica."));
    }

    private void apply() {
        if (!validSize() || !validDensity()) return;
        execute("wm size " + value(width) + "x" + value(height) + " && wm density " + value(density), false, true);
    }

    private void applySize() {
        if (!validSize()) return;
        execute("wm size " + value(width) + "x" + value(height), false, true);
    }

    private void applyDensity() {
        if (!validDensity()) return;
        execute("wm density " + value(density), false, true);
    }

    private boolean validSize() {
        int w=number(width), h=number(height);
        if(w<320||w>7680||h<320||h>7680){status.setText(tr("Resolución inválida. Usa entre 320 y 7680 píxeles por eje."));return false;}
        return true;
    }

    private boolean validDensity() {
        int d=number(density);
        if(d<80||d>1000){status.setText(tr("DPI inválidos. Usa entre 80 y 1000."));return false;}
        return true;
    }

    private int number(EditText e) {
        try{return Integer.parseInt(value(e));}catch(Exception ex){return -1;}
    }
    private String value(EditText e){return e.getText().toString().trim();}

    private String overrideValue(String dump,String type) {
        Matcher m=Pattern.compile("Override " + type + ":\\s*([0-9]+(?:x[0-9]+)?)").matcher(dump);
        return m.find()?m.group(1):"reset";
    }

    private void restore() {
        if(!backup.getBoolean("saved",false)){status.setText(tr("No hay valores guardados."));return;}
        String s=backup.getString("size","reset"), d=backup.getString("density","reset");
        execute("wm size " + safe(s) + " && wm density " + safe(d), true, false, () -> {
            backButton.setEnabled(true);
            status.setText(tr("Resolución anterior restaurada. Pulsa VOLVER para regresar a Pavo."));
        });
    }

    private void resetPhysical() {
        // Do not close the wireless session here. PavoApplication manages its
        // lifetime when the whole app leaves the foreground.
        execute("wm size reset && wm density reset", true, false, () -> {
            backButton.setEnabled(true);
            status.setText(tr("Resolución y DPI físicos restaurados. Pulsa VOLVER para regresar a Pavo."));
        });
    }

    private String safe(String value) {
        if("reset".equals(value)) return "reset";
        return value.matches("[0-9]+(?:x[0-9]+)?")?value:"reset";
    }

    private void execute(String command, boolean clearBackupOnSuccess, boolean captureBackup) {
        execute(command, clearBackupOnSuccess, captureBackup, null);
    }

    private void execute(String command, boolean clearBackupOnSuccess, boolean captureBackup, Runnable onSuccess) {
        backButton.setEnabled(false);
        status.setText(tr("Aplicando cambios…"));
        new Thread(() -> {
            // Snapshot the existing override before changing anything. Keep an
            // unconfirmed snapshot across repeated applies so rollback remains safe.
            if (captureBackup && !(backup.getBoolean("saved", false)
                    && backup.getBoolean("pending_confirmation", false))) {
                String current = runDisplayCommand("wm size; wm density", 5000);
                if (current == null) {
                    runOnUiThread(() -> {
                        backButton.setEnabled(!backup.getBoolean("pending_confirmation", false));
                        status.setText(Build.VERSION.SDK_INT >= 24 && Build.VERSION.SDK_INT < 30
                                ? tr("ADB local no disponible. Vuelve al menú principal y prueba ADB local; si el fabricante no lo permite, inicia Shizuku como alternativa o activa MODO ROOT DE PAVO. No se modificó nada.")
                                : tr("No hay acceso para cambiar la pantalla. Comprueba Depuración USB/inalámbrica o activa MODO ROOT DE PAVO. No se modificó nada."));
                    });
                    return;
                }
                backup.edit().putBoolean("saved", true).putBoolean("pending_confirmation", false)
                        .putString("size", overrideValue(current, "size"))
                        .putString("density", overrideValue(current, "density")).apply();
            }
            String result=runDisplayCommand(command,9000);
            runOnUiThread(() -> {
                if (result == null) {
                    backButton.setEnabled(!backup.getBoolean("pending_confirmation", false));
                    status.setText(Build.VERSION.SDK_INT >= 24 && Build.VERSION.SDK_INT < 30
                            ? tr("No se pudo aplicar. ADB local no respondió o no tiene permisos suficientes; conecta Shizuku desde el menú principal o activa MODO ROOT DE PAVO. No se aplicó el cambio.")
                            : tr("No se pudo aplicar. Comprueba ADB local/inalámbrico o activa MODO ROOT DE PAVO. No se aplicó el cambio."));
                } else {
                    if (clearBackupOnSuccess) {
                        safetyHandler.removeCallbacks(rollbackTask);
                        backup.edit().clear().apply();
                        status.setText(tr("Restauración aplicada."));
                    } else {
                        prefs.edit().putInt("last_width",number(width)).putInt("last_height",number(height))
                                .putInt("last_density",number(density)).apply();
                        backup.edit().putBoolean("pending_confirmation", true).apply();
                        safetyHandler.removeCallbacks(rollbackTask);
                        safetyHandler.postDelayed(rollbackTask, 20000);
                        status.setText(tr("Cambio aplicado. Confírmalo en 20 segundos para conservarlo."));
                    }
                    showCurrent();
                    if (onSuccess != null) onSuccess.run();
                }
            });
        },"PavoDisplayCommand").start();
    }

    private void confirmChange() {
        if (!backup.getBoolean("saved",false)
                || !backup.getBoolean("pending_confirmation", false)) {
            status.setText(tr("No hay un cambio pendiente de confirmación."));
            return;
        }
        safetyHandler.removeCallbacks(rollbackTask);
        // The snapshot is only a temporary safety net. Once confirmed, discard
        // it instead of retaining a manual "restore previous backup" option.
        backup.edit().clear().apply();
        backButton.setEnabled(true);
        status.setText(tr("Cambio confirmado. Android conservará la resolución y el DPI elegidos."));
    }

    private void returnToPavo() {
        if (!backButton.isEnabled()) return;
        // PavoApplication owns session lifetime. Finishing this screen only
        // returns to Pavo; ADB is closed only if the whole app is left and the
        // FPS overlay is not running.
        setResult(RESULT_OK);
        finish();
    }

    private void showCurrent() {
        DisplayMetrics dm=new DisplayMetrics();
        Display display=((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay();
        display.getRealMetrics(dm);
        info.setText(tr("Actual: ")+dm.widthPixels+" × "+dm.heightPixels+tr(" px · ")+dm.densityDpi+tr(" DPI\nBase detectada: ")+baseWidth+" × "+baseHeight+tr(" px · ")+baseDensity+" DPI");
        if(width.getText().length()==0) width.setText(String.valueOf(prefs.getInt("last_width",dm.widthPixels)));
        if(height.getText().length()==0) height.setText(String.valueOf(prefs.getInt("last_height",dm.heightPixels)));
        if(density.getText().length()==0) density.setText(String.valueOf(prefs.getInt("last_density",dm.densityDpi)));
    }
}
