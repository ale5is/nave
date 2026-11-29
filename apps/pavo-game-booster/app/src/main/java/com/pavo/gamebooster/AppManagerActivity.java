package com.pavo.gamebooster;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class AppManagerActivity extends Activity {
    private LinearLayout list;
    private TextView status;
    private PackageManager pm;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        pm = getPackageManager();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(18,18,18,18);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText("GESTOR DE APLICACIONES");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(22);
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(0xFFFFD18A);
        status.setPadding(0,12,0,12);
        root.addView(status);

        Button refresh = new Button(this);
        refresh.setText("ACTUALIZAR LISTA");
        refresh.setOnClickListener(v -> loadApps());
        root.addView(refresh);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        loadApps();
    }

    private void loadApps() {
        list.removeAllViews();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        Collections.sort(apps, new Comparator<ApplicationInfo>() {
            @Override public int compare(ApplicationInfo a, ApplicationInfo b) {
                return label(a).compareToIgnoreCase(label(b));
            }
        });
        status.setText(apps.size() + " aplicaciones instaladas. " +
                (Build.VERSION.SDK_INT >= 34
                ? "Android 14+: cerrar otras apps requiere privilegios ADB/Shizuku o Root."
                : "El cierre de procesos está sujeto a las restricciones del sistema."));
        for (ApplicationInfo app : apps) addApp(app);
    }

    private String label(ApplicationInfo app) {
        CharSequence value = app.loadLabel(pm);
        return value == null ? app.packageName : value.toString();
    }

    private void addApp(ApplicationInfo app) {
        boolean system = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(12,12,12,12);
        card.setBackgroundColor(0xFF1B2A40);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1,-2);
        cp.bottomMargin = 10;
        list.addView(card,cp);

        TextView name = new TextView(this);
        name.setText(label(app) + (system ? "  · SISTEMA" : "  · DESCARGADA") + "\n" + app.packageName);
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(14);
        card.addView(name);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        Button details = new Button(this);
        details.setText("AJUSTES");
        details.setOnClickListener(v -> {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + app.packageName));
            startActivity(i);
        });
        actions.addView(details,new LinearLayout.LayoutParams(0,-2,1));

        Button stop = new Button(this);
        stop.setText("LIBERAR");
        boolean allowed = Build.VERSION.SDK_INT < 34 || app.packageName.equals(getPackageName());
        stop.setEnabled(allowed);
        stop.setOnClickListener(v -> release(app));
        actions.addView(stop,new LinearLayout.LayoutParams(0,-2,1));

        Button force = new Button(this);
        force.setText("FORZAR · ROOT");
        force.setEnabled(!app.packageName.equals(getPackageName()));
        force.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Forzar detención")
                .setMessage("Se detendrán los procesos de " + label(app) + (system ? ", una aplicación del sistema. Puede dejar de funcionar una parte de Android." : "") + ". ¿Continuar?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Forzar", (dialog, which) -> forceStop(app))
                .show());
        actions.addView(force,new LinearLayout.LayoutParams(0,-2,1));
        card.addView(actions);
    }

    private void forceStop(ApplicationInfo app) {
        if (!app.packageName.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")) return;
        status.setText("Solicitando autorización Root…");
        new Thread(() -> {
            String result = RootShell.run("am force-stop --user current " + app.packageName, 6000);
            runOnUiThread(() -> status.setText(result == null
                    ? "No se pudo forzar la detención. Root ausente, denegado o comando no compatible."
                    : "Se envió force-stop a " + label(app) + "."));
        }, "PavoForceStop").start();
    }

    private void release(ApplicationInfo app) {
        if (Build.VERSION.SDK_INT >= 34 && !app.packageName.equals(getPackageName())) {
            status.setText("Android 14 o superior bloquea a apps normales finalizar procesos de otras aplicaciones. Usa ADB/Shizuku o Root.");
            return;
        }
        try {
            ActivityManager am = (ActivityManager)getSystemService(ACTIVITY_SERVICE);
            am.killBackgroundProcesses(app.packageName);
            status.setText("Solicitud enviada para liberar procesos de " + label(app) +
                    ". Android puede reiniciarlos; esto no equivale a Forzar detención.");
        } catch (SecurityException e) {
            status.setText("El sistema denegó el permiso para liberar esta aplicación.");
        }
    }
}
