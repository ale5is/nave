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
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class AppManagerActivity extends Activity {
    private LinearLayout list;
    private TextView status;
    private PackageManager pm;
    private CheckBox selectAll;
    private Button closeAll;
    private final Set<String> selectedPackages = new LinkedHashSet<>();
    private final List<CheckBox> appChecks = new ArrayList<>();
    private boolean updatingSelection = false;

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

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.VERTICAL);

        Button refresh = new Button(this);
        refresh.setText("ACTUALIZAR LISTA");
        refresh.setOnClickListener(v -> loadApps());
        toolbar.addView(refresh);

        selectAll = new CheckBox(this);
        selectAll.setText("SELECCIONAR TODO");
        selectAll.setTextColor(0xFFFFFFFF);
        selectAll.setTextSize(15);
        selectAll.setPadding(8,8,8,8);
        selectAll.setOnCheckedChangeListener((button, checked) -> {
            if (updatingSelection) return;
            updatingSelection = true;
            selectedPackages.clear();
            if (checked) {
                for (CheckBox item : appChecks) {
                    if (item.isEnabled()) {
                        item.setChecked(true);
                        selectedPackages.add((String)item.getTag());
                    }
                }
            } else {
                for (CheckBox item : appChecks) item.setChecked(false);
            }
            updatingSelection = false;
            updateCloseButton();
        });
        toolbar.addView(selectAll);

        closeAll = new Button(this);
        closeAll.setText("CERRAR TODO");
        closeAll.setEnabled(false);
        closeAll.setOnClickListener(v -> confirmCloseSelected());
        toolbar.addView(closeAll);

        root.addView(toolbar);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));

        setContentView(root);
        loadApps();
    }

    @Override protected void onResume() {
        super.onResume();
        if (status != null) {
            android.content.SharedPreferences queue = getSharedPreferences("hibernation_queue", MODE_PRIVATE);
            if (!queue.getString("queue", "").isEmpty() && !queue.getBoolean("active", false)) {
                status.setText("Cierre sin Root terminado: " + queue.getInt("closed", 0) +
                        " detenidas; " + queue.getInt("skipped", 0) +
                        " omitidas porque Ajustes no mostró un botón compatible.");
            }
        }
    }

    private void loadApps() {
        list.removeAllViews();
        selectedPackages.clear();
        appChecks.clear();
        updatingSelection = true;
        selectAll.setChecked(false);
        updatingSelection = false;

        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        Collections.sort(apps, new Comparator<ApplicationInfo>() {
            @Override public int compare(ApplicationInfo a, ApplicationInfo b) {
                return label(a).compareToIgnoreCase(label(b));
            }
        });

        status.setText(apps.size() + " aplicaciones instaladas. Marca las que quieras detener. " +
                (Build.VERSION.SDK_INT >= 34
                ? "Android 14+: se necesita Root o ADB/Shizuku para detener otras apps."
                : "El cierre masivo requiere Root en este modo."));
        for (ApplicationInfo app : apps) addApp(app);
        updateCloseButton();
    }

    private String label(ApplicationInfo app) {
        CharSequence value = app.loadLabel(pm);
        return value == null ? app.packageName : value.toString();
    }

    private void addApp(ApplicationInfo app) {
        boolean system = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        boolean ownApp = app.packageName.equals(getPackageName());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(8,8,8,8);
        card.setBackgroundColor(0xFF1B2A40);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1,-2);
        cp.bottomMargin = 8;
        list.addView(card,cp);

        CheckBox check = new CheckBox(this);
        check.setTag(app.packageName);
        check.setEnabled(!ownApp);
        check.setText("");
        check.setOnCheckedChangeListener((button, checked) -> {
            if (updatingSelection) return;
            if (checked) selectedPackages.add(app.packageName);
            else selectedPackages.remove(app.packageName);
            updateSelectionHeader();
            updateCloseButton();
        });
        card.addView(check);

        appChecks.add(check);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(4,0,4,0);
        TextView name = new TextView(this);
        name.setText(label(app) + (system ? "  · SISTEMA" : "  · DESCARGADA") +
                (ownApp ? "  · PROTEGIDA" : "") + "\n" + app.packageName);
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(13);
        info.addView(name);

        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0,-2,1);
        card.addView(info,ip);

        Button details = new Button(this);
        details.setText("AJUSTES");
        details.setOnClickListener(v -> {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + app.packageName));
            startActivity(i);
        });
        card.addView(details);
    }

    private void updateSelectionHeader() {
        boolean all = !appChecks.isEmpty();
        boolean any = false;
        for (CheckBox item : appChecks) {
            if (!item.isEnabled()) continue;
            if (!item.isChecked()) all = false;
            else any = true;
        }
        updatingSelection = true;
        selectAll.setChecked(all && any);
        updatingSelection = false;
    }

    private void updateCloseButton() {
        int count = selectedPackages.size();
        closeAll.setEnabled(count > 0);
        closeAll.setText(count == 0 ? "CERRAR TODO" : "CERRAR TODO (" + count + ")");
    }

    private void confirmCloseSelected() {
        if (selectedPackages.isEmpty()) {
            status.setText("Primero marca las aplicaciones o usa SELECCIONAR TODO.");
            return;
        }
        final List<String> targets = new ArrayList<>(selectedPackages);
        int systemCount = 0;
        for (String packageName : targets) {
            try {
                ApplicationInfo info = pm.getApplicationInfo(packageName,0);
                if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) systemCount++;
            } catch (PackageManager.NameNotFoundException ignored) {}
        }
        String warning = "Se intentará forzar la detención de " + targets.size() +
                " aplicaciones (" + systemCount + " del sistema).";
        if (systemCount > 0) warning += "\n\nDetener apps del sistema puede interrumpir funciones de Android, la TV, el launcher o servicios esenciales. No selecciones componentes que estés usando.";
        warning += "\n\n¿Continuar?";
        new AlertDialog.Builder(this)
                .setTitle("Cerrar aplicaciones")
                .setMessage(warning)
                .setNegativeButton("CANCELAR",null)
                .setPositiveButton("CERRAR", (dialog, which) -> forceStopSelected(targets))
                .show();
    }

    private void forceStopSelected(List<String> targets) {
        List<String> safe = new ArrayList<>();
        for (String packageName : targets) {
            if (packageName == null || packageName.equals(getPackageName())) continue;
            if (packageName.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")) safe.add(packageName);
        }
        if (safe.isEmpty()) {
            status.setText("No hay aplicaciones válidas para detener.");
            return;
        }

        closeAll.setEnabled(false);
        status.setText("Solicitando autorización Root y cerrando " + safe.size() + " aplicaciones…");
        StringBuilder command = new StringBuilder();
        for (String packageName : safe) {
            if (command.length() > 0) command.append("; ");
            command.append("am force-stop --user current ").append(packageName);
        }

        new Thread(() -> {
            String result = RootShell.run(command.toString(), Math.max(15000, safe.size() * 1200L));
            if (result != null) {
                runOnUiThread(() -> {
                    status.setText("Se enviaron órdenes Root de cierre para " + safe.size() +
                            " aplicaciones. Android puede reiniciar algunos servicios automáticamente.");
                    clearSelection();
                });
                return;
            }
            runOnUiThread(() -> {
                if (HibernationAccessibilityService.isEnabled(this)) {
                    status.setText("Modo sin Root: automatizando Ajustes del sistema para cerrar las aplicaciones marcadas…");
                    HibernationAccessibilityService.startBatch(this, safe);
                    clearSelection();
                } else {
                    new AlertDialog.Builder(this)
                            .setTitle("Permiso de accesibilidad necesario")
                            .setMessage("Como Hibernator, Pavo necesita el servicio de Accesibilidad para abrir la ficha de cada aplicación y pulsar «Forzar detención». No usa Root, pero Android requiere que actives este permiso manualmente. El servicio solo automatiza esta operación cuando tú la inicias.")
                            .setNegativeButton("CANCELAR", null)
                            .setPositiveButton("ABRIR ACCESIBILIDAD", (d, w) ->
                                    startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                            .show();
                }
            });
        }, "PavoCloseAll").start();
    }

    private void clearSelection() {
        selectedPackages.clear();
        updatingSelection = true;
        for (CheckBox item : appChecks) item.setChecked(false);
        selectAll.setChecked(false);
        updatingSelection = false;
        updateCloseButton();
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
