package com.pavo.gamebooster;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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
    private TextView status, section;
    private PackageManager pm;
    private CheckBox selectAll;
    private Button closeAll;
    private final Set<String> selectedPackages = new LinkedHashSet<>();
    private final List<CheckBox> appChecks = new ArrayList<>();
    private final List<ApplicationInfo> userApps = new ArrayList<>(), systemApps = new ArrayList<>();
    private boolean updatingSelection = false, showingSystem = false;
    private String homePackage, keyboardPackage;
    private final Set<String> accessibilityPackages = new LinkedHashSet<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        pm = getPackageManager();
        resolveProtectedPackages();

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
        status.setPadding(0,10,0,10);
        root.addView(status);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        Button userTab = new Button(this);
        userTab.setText("INSTALADAS");
        userTab.setOnClickListener(v -> { showingSystem=false; renderApps(); });
        Button systemTab = new Button(this);
        systemTab.setText("SISTEMA");
        systemTab.setOnClickListener(v -> { showingSystem=true; renderApps(); });
        tabs.addView(userTab,new LinearLayout.LayoutParams(0,-2,1));
        tabs.addView(systemTab,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(tabs);

        section = new TextView(this);
        section.setTextColor(0xFFFFFFFF);
        section.setTextSize(16);
        section.setPadding(0,10,0,4);
        root.addView(section);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.VERTICAL);

        Button refresh = new Button(this);
        refresh.setText("ACTUALIZAR LISTA");
        refresh.setOnClickListener(v -> loadApps());
        toolbar.addView(refresh);

        Button recommended = new Button(this);
        recommended.setText("SELECCIONAR RECOMENDADAS SEGURAS");
        recommended.setOnClickListener(v -> selectRecommended());
        toolbar.addView(recommended);

        selectAll = new CheckBox(this);
        selectAll.setText("SELECCIONAR TODO EN ESTA PESTAÑA");
        selectAll.setTextColor(0xFFFFFFFF);
        selectAll.setTextSize(14);
        selectAll.setOnCheckedChangeListener((button, checked) -> {
            if (updatingSelection) return;
            updatingSelection = true;
            for (CheckBox item : appChecks) {
                if (item.isEnabled()) {
                    item.setChecked(checked);
                    String pkg=(String)item.getTag();
                    if(checked) selectedPackages.add(pkg); else selectedPackages.remove(pkg);
                }
            }
            updatingSelection = false;
            updateCloseButton();
        });
        toolbar.addView(selectAll);

        closeAll = new Button(this);
        closeAll.setText("CERRAR SELECCIONADAS");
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

    private void resolveProtectedPackages() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null) homePackage = ri.activityInfo.packageName;
        } catch (Exception ignored) {}
        try {
            String ime = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime != null && ime.contains("/")) keyboardPackage = ime.substring(0,ime.indexOf('/'));
        } catch (Exception ignored) {}
        try {
            String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled != null) {
                for (String component : enabled.split(":")) {
                    int slash = component.indexOf('/');
                    if (slash > 0) accessibilityPackages.add(component.substring(0,slash));
                }
            }
        } catch (Exception ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        if (status != null) {
            android.content.SharedPreferences queue = getSharedPreferences("hibernation_queue", MODE_PRIVATE);
            if (!queue.getString("queue", "").isEmpty() && !queue.getBoolean("active", false)) {
                status.setText("Cierre sin Root terminado: " + queue.getInt("closed", 0) +
                        " detenidas; " + queue.getInt("skipped", 0) + " omitidas.");
            }
        }
    }

    private void loadApps() {
        userApps.clear(); systemApps.clear();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        for (ApplicationInfo app : apps) {
            boolean system = (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            if(system) systemApps.add(app); else userApps.add(app);
        }
        Comparator<ApplicationInfo> order=(a,b)->label(a).compareToIgnoreCase(label(b));
        Collections.sort(userApps,order); Collections.sort(systemApps,order);
        renderApps();
    }

    private void renderApps() {
        selectedPackages.clear();
        appChecks.clear();
        list.removeAllViews();
        updatingSelection=true; selectAll.setChecked(false); updatingSelection=false;
        List<ApplicationInfo> apps=showingSystem?systemApps:userApps;
        section.setText((showingSystem?"APLICACIONES DEL SISTEMA":"APLICACIONES INSTALADAS")+
                " · "+apps.size());
        status.setText(showingSystem
                ? "Las apps del sistema se muestran aparte. Los componentes esenciales están protegidos y no se pueden seleccionar."
                : "Estas aplicaciones no forman parte del sistema. Puedes elegir recomendaciones seguras o marcar manualmente.");
        for(ApplicationInfo app:apps) addApp(app,showingSystem);
        updateCloseButton();
    }

    private String label(ApplicationInfo app) {
        CharSequence value=app.loadLabel(pm);
        return value==null?app.packageName:value.toString();
    }

    private boolean protectedPackage(ApplicationInfo app, boolean system) {
        String p=app.packageName;
        if(p.equals(getPackageName()) || p.equals(homePackage) || p.equals(keyboardPackage) || accessibilityPackages.contains(p)) return true;
        if(system && (p.equals("android") || p.startsWith("com.android.") ||
                p.equals("com.google.android.gms") || p.equals("com.google.android.gsf"))) return true;
        return false;
    }

    private void addApp(ApplicationInfo app, boolean system) {
        boolean own=app.packageName.equals(getPackageName());
        boolean protectedApp=protectedPackage(app,system);
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(8,8,8,8);
        card.setBackgroundColor(0xFF1B2A40);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);
        cp.bottomMargin=8; list.addView(card,cp);

        CheckBox check=new CheckBox(this);
        check.setTag(app.packageName);
        check.setEnabled(!protectedApp);
        check.setText("");
        check.setOnCheckedChangeListener((button,checked)->{
            if(updatingSelection)return;
            if(checked)selectedPackages.add(app.packageName);else selectedPackages.remove(app.packageName);
            updateSelectionHeader(); updateCloseButton();
        });
        card.addView(check); appChecks.add(check);

        TextView name=new TextView(this);
        String suffix=protectedApp?" · PROTEGIDA":(system?" · SISTEMA":" · INSTALADA");
        name.setText(label(app)+suffix+"\n"+app.packageName);
        name.setTextColor(0xFFFFFFFF); name.setTextSize(13);
        card.addView(name,new LinearLayout.LayoutParams(0,-2,1));

        Button details=new Button(this);
        details.setText("AJUSTES");
        details.setOnClickListener(v->{
            Intent i=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+app.packageName));
            startActivity(i);
        });
        card.addView(details);
    }

    private void selectRecommended() {
        if(showingSystem) {
            status.setText("Las recomendaciones automáticas solo incluyen aplicaciones instaladas por el usuario.");
            return;
        }
        updatingSelection=true;
        selectedPackages.clear();
        for(CheckBox item:appChecks) {
            boolean safe=item.isEnabled();
            item.setChecked(safe);
            if(safe)selectedPackages.add((String)item.getTag());
        }
        updatingSelection=false;
        updateSelectionHeader(); updateCloseButton();
        status.setText(selectedPackages.size()+" aplicaciones instaladas seleccionadas. Launcher, teclado y Pavo quedan excluidos.");
    }

    private void updateSelectionHeader() {
        boolean all=!appChecks.isEmpty(), any=false;
        for(CheckBox item:appChecks) {
            if(!item.isEnabled())continue;
            if(!item.isChecked())all=false;else any=true;
        }
        updatingSelection=true; selectAll.setChecked(all&&any); updatingSelection=false;
    }

    private void updateCloseButton() {
        int count=selectedPackages.size();
        closeAll.setEnabled(count>0);
        closeAll.setText(count==0?"CERRAR SELECCIONADAS":"CERRAR SELECCIONADAS ("+count+")");
    }

    private void confirmCloseSelected() {
        if(selectedPackages.isEmpty()){status.setText("Selecciona aplicaciones primero.");return;}
        final List<String> targets=new ArrayList<>(selectedPackages);
        String warning="Se intentará forzar la detención de "+targets.size()+" aplicaciones.";
        if(showingSystem) warning+="\n\nATENCIÓN: detener servicios del sistema puede afectar funciones del teléfono. Los componentes esenciales conocidos están bloqueados, pero revisa cada selección.";
        else warning+="\n\nLas apps instaladas pueden perder tareas o notificaciones hasta que vuelvan a abrirse.";
        new AlertDialog.Builder(this).setTitle("Confirmar cierre").setMessage(warning)
                .setNegativeButton("CANCELAR",null)
                .setPositiveButton("CERRAR",(dialog,which)->forceStopSelected(targets)).show();
    }

    private void forceStopSelected(List<String> targets) {
        List<String> safe=new ArrayList<>();
        for(String p:targets) {
            if(p==null || p.equals(getPackageName()))continue;
            if(p.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))safe.add(p);
        }
        if(safe.isEmpty()){status.setText("No hay aplicaciones válidas.");return;}
        closeAll.setEnabled(false);
        status.setText("Ejecutando cierre…");
        StringBuilder command=new StringBuilder();
        for(String p:safe){if(command.length()>0)command.append("; ");command.append("am force-stop --user current ").append(p);}
        new Thread(()->{
            String result=RootShell.run(command.toString(),Math.max(15000,safe.size()*1200L));
            if(result!=null){
                runOnUiThread(()->{status.setText(safe.size()+" órdenes de cierre enviadas. Android puede reiniciar algunos servicios.");clearSelection();});
                return;
            }
            runOnUiThread(()->{
                if(HibernationAccessibilityService.isEnabled(this)){
                    status.setText("Automatizando los ajustes de Android…");
                    HibernationAccessibilityService.startBatch(this,safe); clearSelection();
                } else {
                    new AlertDialog.Builder(this).setTitle("Permiso de accesibilidad")
                            .setMessage("Sin Root, activa Accesibilidad para automatizar Forzar detención desde Ajustes. Android limita el cierre de otras apps.")
                            .setNegativeButton("CANCELAR",null)
                            .setPositiveButton("ABRIR AJUSTES",(d,w)->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))).show();
                }
            });
        },"PavoCloseAll").start();
    }

    private void clearSelection() {
        selectedPackages.clear(); updatingSelection=true;
        for(CheckBox item:appChecks)item.setChecked(false);
        selectAll.setChecked(false); updatingSelection=false; updateCloseButton();
    }
}
