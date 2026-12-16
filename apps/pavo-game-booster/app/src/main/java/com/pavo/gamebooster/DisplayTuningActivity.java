package com.pavo.gamebooster;

import android.app.Activity;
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
    private android.content.SharedPreferences prefs;
    private final android.os.Handler safetyHandler = new android.os.Handler();
    private final Runnable rollbackTask = () -> {
        if (prefs.getBoolean("saved", false)) {
            status.setText("Tiempo agotado: restaurando automáticamente la pantalla…");
            restore();
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("display_backup", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20,20,20,20);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText("RESOLUCIÓN Y DENSIDAD");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(22);
        root.addView(title);

        info = new TextView(this);
        info.setTextColor(0xFFEAF2FF);
        info.setPadding(0,16,0,8);
        root.addView(info);

        status = new TextView(this);
        status.setTextColor(0xFFFFD18A);
        status.setPadding(0,4,0,12);
        root.addView(status);

        width = field("Ancho en píxeles");
        height = field("Alto en píxeles");
        density = field("Densidad DPI");
        root.addView(width); root.addView(height); root.addView(density);

        addButton(root,"PERFIL 720p VERTICAL",v -> setProfile(720,1280));
        addButton(root,"PERFIL 1080p VERTICAL",v -> setProfile(1080,1920));
        addButton(root,"APLICAR RESOLUCIÓN + DPI",v -> apply());
        addButton(root,"SOLO RESOLUCIÓN",v -> applySize());
        addButton(root,"SOLO DENSIDAD",v -> applyDensity());
        addButton(root,"RESTAURAR VALORES GUARDADOS",v -> restore());
        addButton(root,"RESTABLECER VALORES FÍSICOS",v -> resetPhysical());
        addButton(root,"CONFIRMAR CAMBIO DE PANTALLA",v -> confirmChange());

        TextView note = new TextView(this);
        note.setText("\nEsta versión requiere Root (su). Antes de aplicar se guarda el override anterior. Cada cambio inicia una ventana de confirmación de 20 segundos; mantén esta pantalla abierta para permitir la reversión automática. Los perfiles solo rellenan los campos: no aplican cambios por sí solos.");
        note.setTextColor(0xFFFFD18A);
        root.addView(note);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        showCurrent();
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

    private void setProfile(int w, int h) {
        width.setText(String.valueOf(w));
        height.setText(String.valueOf(h));
        status.setText("Perfil cargado. Revisa los valores y pulsa Aplicar cuando estés listo.");
    }

    private void apply() {
        if (!validSize() || !validDensity()) return;
        if (!saveOriginal()) return;
        execute("wm size " + value(width) + "x" + value(height) + " && wm density " + value(density));
    }

    private void applySize() {
        if (!validSize()) return;
        if (!saveOriginal()) return;
        execute("wm size " + value(width) + "x" + value(height));
    }

    private void applyDensity() {
        if (!validDensity()) return;
        if (!saveOriginal()) return;
        execute("wm density " + value(density));
    }

    private boolean validSize() {
        int w=number(width), h=number(height);
        if(w<320||w>7680||h<320||h>7680){status.setText("Resolución inválida. Rango permitido: 320–7680 px por eje.");return false;}
        return true;
    }

    private boolean validDensity() {
        int d=number(density);
        if(d<80||d>1000){status.setText("DPI inválidos. Rango permitido: 80–1000.");return false;}
        return true;
    }

    private int number(EditText e) {
        try{return Integer.parseInt(value(e));}catch(Exception ex){return -1;}
    }
    private String value(EditText e){return e.getText().toString().trim();}

    private boolean saveOriginal() {
        if(prefs.getBoolean("saved",false)) return true;
        String size=RootShell.run("wm size",3000);
        String dpi=RootShell.run("wm density",3000);
        if(size==null||dpi==null){status.setText("No se pudo obtener acceso Root. No se aplicó ningún cambio.");return false;}
        prefs.edit().putBoolean("saved",true).putString("size",overrideValue(size,"size"))
                .putString("density",overrideValue(dpi,"density")).apply();
        return true;
    }

    private String overrideValue(String dump,String type) {
        Matcher m=Pattern.compile("Override " + type + ":\\s*([0-9]+(?:x[0-9]+)?)").matcher(dump);
        return m.find()?m.group(1):"reset";
    }

    private void restore() {
        if(!prefs.getBoolean("saved",false)){status.setText("No hay valores guardados.");return;}
        String s=prefs.getString("size","reset"), d=prefs.getString("density","reset");
        executeWithBackup("wm size " + safe(s) + " && wm density " + safe(d));
    }

    private void resetPhysical() {
        if (!saveOriginal()) return;
        executeWithBackup("wm size reset && wm density reset");
    }

    private String safe(String value) {
        if("reset".equals(value)) return "reset";
        return value.matches("[0-9]+(?:x[0-9]+)?")?value:"reset";
    }

    private void execute(String command) {
        runCommand(command, false);
    }

    private void executeWithBackup(String command) {
        runCommand(command, true);
    }

    private void runCommand(String command, boolean clearBackupOnSuccess) {
        status.setText("Aplicando cambios…");
        new Thread(() -> {
            String result=RootShell.run(command,7000);
            runOnUiThread(() -> {
                if (result == null) {
                    status.setText("No se pudo aplicar. Se conservó el respaldo anterior.");
                } else {
                    if (clearBackupOnSuccess) {
                        safetyHandler.removeCallbacks(rollbackTask);
                        prefs.edit().clear().apply();
                        status.setText("Restauración aplicada.");
                    } else {
                        safetyHandler.removeCallbacks(rollbackTask);
                        safetyHandler.postDelayed(rollbackTask, 20000);
                        status.setText("Cambio aplicado. Tienes 20 segundos para confirmarlo; si no, se intentará restaurar automáticamente.");
                    }
                    showCurrent();
                }
            });
        },"PavoDisplayCommand").start();
    }

    private void confirmChange() {
        safetyHandler.removeCallbacks(rollbackTask);
        status.setText("Cambio confirmado. El respaldo original se conserva para restaurarlo manualmente.");
    }

    private void showCurrent() {
        DisplayMetrics dm=new DisplayMetrics();
        WindowManager wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        Display display=wm.getDefaultDisplay();
        display.getRealMetrics(dm);
        info.setText("Pantalla detectada: "+dm.widthPixels+" × "+dm.heightPixels+" px · "+dm.densityDpi+" DPI\n"+
                "El ajuste global se realiza con wm y requiere permisos privilegiados.");
        if(width.getText().length()==0) width.setText(String.valueOf(dm.widthPixels));
        if(height.getText().length()==0) height.setText(String.valueOf(dm.heightPixels));
        if(density.getText().length()==0) density.setText(String.valueOf(dm.densityDpi));
    }

    @Override protected void onDestroy() {
        safetyHandler.removeCallbacks(rollbackTask);
        super.onDestroy();
    }
}
