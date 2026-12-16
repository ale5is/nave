package com.pavo.gamebooster;

import android.app.Activity;
import android.app.AlertDialog;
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

public class DisplayTuningActivity extends Activity {
    private EditText width, height, density;
    private TextView info, status;
    private android.content.SharedPreferences prefs, backup;
    private final android.os.Handler safetyHandler = new android.os.Handler();
    private final Runnable rollbackTask = () -> {
        // A saved manual backup is not necessarily an unconfirmed change.
        // Only the explicit pending flag authorizes the timed rollback.
        if (backup.getBoolean("saved", false) && backup.getBoolean("pending_confirmation", false)) {
            backup.edit().putBoolean("pending_confirmation", false).apply();
            status.setText("Tiempo agotado: restaurando automáticamente la pantalla…");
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
        title.setText("PANTALLA · RESOLUCIÓN Y DPI");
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

        TextView profilesTitle = text(17);
        profilesTitle.setText("PERFILES ADAPTADOS A TU PANTALLA");
        root.addView(profilesTitle);
        TextView profilesHint = text(13);
        profilesHint.setText("Los perfiles mantienen la orientación y proporción de tu pantalla. Solo rellenan los campos; tú decides cuándo aplicar.");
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
        custom.setText("CONFIGURACIÓN PERSONALIZADA");
        custom.setPadding(0,18,0,4);
        root.addView(custom);
        width = field("Ancho (px)");
        height = field("Alto (px)");
        density = field("Densidad (DPI)");
        root.addView(width); root.addView(height); root.addView(density);

        addButton(root,"APLICAR RESOLUCIÓN + DPI",v -> apply());
        addButton(root,"APLICAR SOLO RESOLUCIÓN",v -> applySize());
        addButton(root,"APLICAR SOLO DPI",v -> applyDensity());
        addButton(root,"CONFIRMAR Y CONSERVAR CAMBIO",v -> confirmChange());
        addButton(root,"RESTAURAR RESPALDO ANTERIOR",v -> restore());
        addButton(root,"VOLVER A RESOLUCIÓN FÍSICA",v -> resetPhysical());

        TextView note = text(13);
        note.setText("\nRequiere Root (su). Android guarda el tamaño aplicado incluso al cerrar Pavo o reiniciar el teléfono. Después de aplicar, tienes 20 segundos para confirmar; si no confirmas, Pavo intentará volver al ajuste anterior. Mantén esta pantalla abierta durante esos 20 segundos.");
        note.setTextColor(0xFFFFD18A);
        note.setPadding(0,14,0,0);
        root.addView(note);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        loadBaseline();
        showCurrent();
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
        b.setText(label);
        b.setOnClickListener(click::run);
        root.addView(b);
    }

    private void addProfileButton(LinearLayout row, String label, int percent) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setOnClickListener(v -> setProfile(percent));
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void loadBaseline() {
        DisplayMetrics dm = new DisplayMetrics();
        Display display = ((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay();
        display.getRealMetrics(dm);

        // Prefer the panel's physical display mode. getRealMetrics() can report
        // the active wm size override, so it must not become the physical base.
        int detectedWidth = 0;
        int detectedHeight = 0;
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            try {
                // Use the largest supported physical mode, not just the active
                // mode, because a wm size override may change the active mode.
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

        // wm reports both Physical and Override values. Read only the physical
        // entries; this also provides a fallback on devices without Display.Mode.
        String wm = RootShell.runShell("wm size; wm density", 3000);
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

        // Keep the last known physical baseline only when Android exposes no
        // physical information at all. Never overwrite it with an active override.
        if (detectedWidth <= 0 || detectedHeight <= 0) {
            detectedWidth = prefs.getInt("base_width", dm.widthPixels);
            detectedHeight = prefs.getInt("base_height", dm.heightPixels);
        }
        if (detectedDensity <= 0) {
            detectedDensity = prefs.getInt("base_density", dm.densityDpi);
        }

        baseWidth = detectedWidth;
        baseHeight = detectedHeight;
        baseDensity = detectedDensity;
        prefs.edit().putInt("base_width", baseWidth).putInt("base_height", baseHeight)
                .putInt("base_density", baseDensity).apply();
    }

    private void setProfile(int percent) {
        int w = Math.max(320, (baseWidth * percent / 100) & ~1);
        int h = Math.max(320, (baseHeight * percent / 100) & ~1);
        int dpi = Math.max(80, Math.min(1000, Math.round(baseDensity * percent / 100f)));
        width.setText(String.valueOf(w));
        height.setText(String.valueOf(h));
        density.setText(String.valueOf(dpi));
        status.setText("Perfil " + percent + "% calculado desde " + baseWidth + " × " + baseHeight + ". Revisa y aplica.");
    }

    private void apply() {
        if (!validSize() || !validDensity()) return;
        if (!saveOriginal()) return;
        execute("wm size " + value(width) + "x" + value(height) + " && wm density " + value(density), false);
    }

    private void applySize() {
        if (!validSize() || !saveOriginal()) return;
        execute("wm size " + value(width) + "x" + value(height), false);
    }

    private void applyDensity() {
        if (!validDensity() || !saveOriginal()) return;
        execute("wm density " + value(density), false);
    }

    private boolean validSize() {
        int w=number(width), h=number(height);
        if(w<320||w>7680||h<320||h>7680){status.setText("Resolución inválida. Usa entre 320 y 7680 píxeles por eje.");return false;}
        return true;
    }

    private boolean validDensity() {
        int d=number(density);
        if(d<80||d>1000){status.setText("DPI inválidos. Usa entre 80 y 1000.");return false;}
        return true;
    }

    private int number(EditText e) {
        try{return Integer.parseInt(value(e));}catch(Exception ex){return -1;}
    }
    private String value(EditText e){return e.getText().toString().trim();}

    private boolean saveOriginal() {
        // Keep the original snapshot while a change is awaiting confirmation.
        // Once confirmed, the next apply must snapshot the then-current values,
        // not reuse the stale backup from the previous resolution change.
        if (backup.getBoolean("saved", false)
                && backup.getBoolean("pending_confirmation", false)) return true;
        String current=RootShell.run("wm size; wm density",5000);
        if(current==null){status.setText("No se pudo obtener Root. No se aplicó ningún cambio.");return false;}
        // Do not arm rollback until the requested wm command succeeds.
        backup.edit().putBoolean("saved",true).putBoolean("pending_confirmation",false)
                .putString("size",overrideValue(current,"size"))
                .putString("density",overrideValue(current,"density")).apply();
        return true;
    }

    private String overrideValue(String dump,String type) {
        Matcher m=Pattern.compile("Override " + type + ":\\s*([0-9]+(?:x[0-9]+)?)").matcher(dump);
        return m.find()?m.group(1):"reset";
    }

    private void restore() {
        if(!backup.getBoolean("saved",false)){status.setText("No hay valores guardados.");return;}
        String s=backup.getString("size","reset"), d=backup.getString("density","reset");
        execute("wm size " + safe(s) + " && wm density " + safe(d), true);
    }

    private void resetPhysical() {
        if (!saveOriginal()) return;
        execute("wm size reset && wm density reset", true);
    }

    private String safe(String value) {
        if("reset".equals(value)) return "reset";
        return value.matches("[0-9]+(?:x[0-9]+)?")?value:"reset";
    }

    private void execute(String command, boolean clearBackupOnSuccess) {
        status.setText("Aplicando cambios…");
        new Thread(() -> {
            String result=RootShell.run(command,9000);
            runOnUiThread(() -> {
                if (result == null) {
                    status.setText("No se pudo aplicar. Se conservó el respaldo anterior.");
                } else {
                    if (clearBackupOnSuccess) {
                        safetyHandler.removeCallbacks(rollbackTask);
                        backup.edit().clear().apply();
                        status.setText("Restauración aplicada.");
                    } else {
                        prefs.edit().putInt("last_width",number(width)).putInt("last_height",number(height))
                                .putInt("last_density",number(density)).apply();
                        backup.edit().putBoolean("pending_confirmation", true).apply();
                        safetyHandler.removeCallbacks(rollbackTask);
                        safetyHandler.postDelayed(rollbackTask, 20000);
                        status.setText("Cambio aplicado. Confírmalo en 20 segundos para conservarlo.");
                    }
                    showCurrent();
                }
            });
        },"PavoDisplayCommand").start();
    }

    private void confirmChange() {
        if (!backup.getBoolean("saved",false)
                || !backup.getBoolean("pending_confirmation", false)) {
            status.setText("No hay un cambio pendiente de confirmación.");
            return;
        }
        safetyHandler.removeCallbacks(rollbackTask);
        // Preserve the snapshot for the manual RESTORE button, but mark it as
        // no longer eligible for automatic rollback.
        backup.edit().putBoolean("pending_confirmation", false).apply();
        status.setText("Cambio confirmado. Android conservará la resolución y el DPI elegidos.");
    }

    private void showCurrent() {
        DisplayMetrics dm=new DisplayMetrics();
        Display display=((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay();
        display.getRealMetrics(dm);
        info.setText("Actual: "+dm.widthPixels+" × "+dm.heightPixels+" px · "+dm.densityDpi+" DPI\nBase detectada: "+baseWidth+" × "+baseHeight+" px · "+baseDensity+" DPI");
        if(width.getText().length()==0) width.setText(String.valueOf(prefs.getInt("last_width",dm.widthPixels)));
        if(height.getText().length()==0) height.setText(String.valueOf(prefs.getInt("last_height",dm.heightPixels)));
        if(density.getText().length()==0) density.setText(String.valueOf(prefs.getInt("last_density",dm.densityDpi)));
    }
}
