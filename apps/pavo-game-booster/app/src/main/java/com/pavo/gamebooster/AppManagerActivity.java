package com.pavo.gamebooster;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class AppManagerActivity extends LocalizedActivity {
    private LinearLayout list;
    private TextView status, section;
    private PackageManager pm;
    private CheckBox selectAll;
    private Button closeAll;
    private Dialog cleanupDialog;
    private TextView cleanupProgress;
    private ProgressBar cleanupBar;
    private LinearLayout contentRoot;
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
        contentRoot = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(18,18,18,18);
        root.setBackgroundColor(0xFF101827);

        TextView title = new TextView(this);
        title.setText(tr("GESTOR DE APLICACIONES"));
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
        userTab.setText(tr("INSTALADAS"));
        userTab.setOnClickListener(v -> { showingSystem=false; renderApps(); });
        Button systemTab = new Button(this);
        systemTab.setText(tr("SISTEMA"));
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

        selectAll = new CheckBox(this);
        selectAll.setText(tr("SELECCIONAR TODO"));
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
        closeAll.setText(tr("CERRAR TODO"));
        closeAll.setEnabled(false);
        closeAll.setOnClickListener(v -> confirmCloseSelected());
        toolbar.addView(closeAll);

        Button globalCache = new Button(this);
        globalCache.setText(R.string.clear_global_cache);
        globalCache.setOnClickListener(v -> confirmGlobalCacheCleanup());
        toolbar.addView(globalCache);

        Button recommended = new Button(this);
        recommended.setText(tr("SELECCIONAR RECOMENDADAS SEGURAS"));
        recommended.setOnClickListener(v -> selectRecommended());
        toolbar.addView(recommended);

        Button refresh = new Button(this);
        refresh.setText(tr("ACTUALIZAR LISTA"));
        refresh.setOnClickListener(v -> loadApps());
        toolbar.addView(refresh);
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
                status.setText(tr("Cierre sin Root terminado: ") + queue.getInt("closed", 0) +
                        tr(" detenidas; ") + queue.getInt("skipped", 0) + tr(" omitidas."));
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
        section.setText(tr(showingSystem?"APLICACIONES DEL SISTEMA":"APLICACIONES INSTALADAS")+
                " · "+apps.size());
        status.setText(showingSystem
                ? tr("Las apps del sistema se muestran aparte. Los componentes esenciales están protegidos y no se pueden seleccionar.")
                : tr("Estas aplicaciones no forman parte del sistema. Puedes elegir recomendaciones seguras o marcar manualmente."));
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
        check.setText(tr(""));
        check.setOnCheckedChangeListener((button,checked)->{
            if(updatingSelection)return;
            if(checked)selectedPackages.add(app.packageName);else selectedPackages.remove(app.packageName);
            updateSelectionHeader(); updateCloseButton();
        });
        card.addView(check); appChecks.add(check);

        TextView name=new TextView(this);
        String suffix=protectedApp?" · "+tr("PROTEGIDA"):(system?" · "+tr("SISTEMA"):" · "+tr("INSTALADA"));
        name.setText(label(app)+suffix+"\n"+app.packageName);
        name.setTextColor(0xFFFFFFFF); name.setTextSize(13);
        card.addView(name,new LinearLayout.LayoutParams(0,-2,1));

        Button details=new Button(this);
        details.setText(tr("AJUSTES"));
        details.setOnClickListener(v->{
            Intent i=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+app.packageName));
            startActivity(i);
        });
        card.addView(details);
    }

    private void selectRecommended() {
        if(showingSystem) {
            status.setText(tr("Las recomendaciones automáticas solo incluyen aplicaciones instaladas por el usuario."));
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
        status.setText(selectedPackages.size()+tr(" aplicaciones instaladas seleccionadas. Launcher, teclado y Pavo quedan excluidos."));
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
        closeAll.setText(count==0?tr("CERRAR TODO"):tr("CERRAR TODO")+" ("+count+")");
    }

    private void confirmCloseSelected() {
        if(selectedPackages.isEmpty()){status.setText(tr("Selecciona aplicaciones primero."));return;}
        final List<String> targets=new ArrayList<>(selectedPackages);
        String warning=tr("Se intentará forzar la detención de ")+targets.size()+tr(" aplicaciones.");
        if(showingSystem) warning+=tr("\n\nATENCIÓN: detener servicios del sistema puede afectar funciones del teléfono. Los componentes esenciales conocidos están bloqueados, pero revisa cada selección.");
        else warning+=tr("\n\nLas apps instaladas pueden perder tareas o notificaciones hasta que vuelvan a abrirse.");
        new AlertDialog.Builder(this).setTitle(tr("Confirmar cierre")).setMessage(warning)
                .setNegativeButton("CANCELAR",null)
                .setPositiveButton("CERRAR",(dialog,which)->forceStopSelected(targets)).show();
    }

    private void forceStopSelected(List<String> targets) {
        List<String> safe=new ArrayList<>();
        for(String p:targets) {
            if(p==null || p.equals(getPackageName()))continue;
            if(p.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))safe.add(p);
        }
        if(safe.isEmpty()){status.setText(tr("No hay aplicaciones válidas."));return;}
        closeAll.setEnabled(false);
        showCleanupScreen(safe.size());
        new Thread(()->{
            if (!RootShell.isRootMode()) {
                // Always probe the local transport first, even when Shizuku is
                // already running. Shizuku remains a fallback, not the default.
                boolean localAdbReady = LegacyAdbClient.isSupported()
                        && LegacyAdbClient.connect(this) == null;
                boolean privilegedReady = localAdbReady || ShizukuCommandClient.isShizukuConnected()
                        || (AdbCompat.isSupported() && AdbCompat.isConnected());
                if (!privilegedReady) {
                    runOnUiThread(() -> {
                        dismissCleanupScreen();
                        if (Build.VERSION.SDK_INT >= 30) showWirelessAdbSetupPrompt();
                        else runAccessibilityFallback(safe);
                    });
                    return;
                }
            }
            final int[] counts = new int[5]; // stopped, cache cleared, stop failures, cache failures, unsupported cache-only
            final boolean[] adbCommandRejected = {false};
            for (int i = 0; i < safe.size(); i++) {
                String pkg = safe.get(i);
                final int current = i + 1;
                final int percentBefore = Math.round(i * 100f / safe.size());
                runOnUiThread(() -> {
                    if (cleanupProgress != null) cleanupProgress.setText(
                            tr("Procesando ") + pkg + "\n" + current + tr(" de ") + safe.size()
                                    + tr(" aplicaciones · ") + percentBefore + "%");
                    if (cleanupBar != null) cleanupBar.setProgress(current - 1);
                });
                String stopResult = runMaintenanceCommand("am force-stop --user current " + pkg);
                if (stopResult != null) counts[0]++;
                else {
                    counts[2]++;
                    if (!RootShell.isRootMode() && Build.VERSION.SDK_INT >= 24
                            && Build.VERSION.SDK_INT < 30 && !ShizukuCommandClient.isShizukuConnected()) {
                        adbCommandRejected[0] = true;
                    }
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    String cacheResult = runMaintenanceCommand("pm clear --user current --cache-only " + pkg);
                    if (cacheResult != null && cacheResult.toLowerCase().contains("success")) counts[1]++;
                    else {
                        counts[3]++;
                        Log.w("PavoAppManager", "Cache-only clear failed for " + pkg
                                + (cacheResult == null ? " (command rejected or unavailable)" : ": " + cacheResult));
                    }
                } else {
                    // Android 11 and 12 do not expose pm clear --cache-only.
                    // Never replace it with pm clear: that would erase app data.
                    counts[4]++;
                }
                final int completed = current;
                final int percent = Math.round(completed * 100f / safe.size());
                runOnUiThread(() -> {
                    if (cleanupProgress != null) cleanupProgress.setText(
                            tr("Procesadas ") + completed + tr(" de ") + safe.size() + tr(" aplicaciones · ") + percent + "%");
                    if (cleanupBar != null) cleanupBar.setProgress(completed);
                });
            }
            runOnUiThread(()->{
                dismissCleanupScreen();
                status.setText(tr("Proceso terminado: ") + counts[0] + tr(" detenidas, ") + counts[1]
                        + tr(" cachés limpiadas, ") + counts[2] + tr(" cierres fallidos y ") + counts[3]
                        + tr(" cachés no disponibles y ") + counts[4] + tr(" sin soporte de limpieza selectiva.")
                        + (counts[4] > 0 ? tr(" Android anterior a 13 no ofrece pm clear --cache-only; se conservaron los datos y cachés.") : "")
                        + tr(" No se borraron datos personales."));
                if (adbCommandRejected[0]) {
                    status.append(tr(" ADB local no pudo ejecutar todos los cierres; prueba Shizuku como alternativa."));
                    runAccessibilityFallback(safe);
                } else {
                    clearSelection();
                }
            });
        },"PavoCloseAll").start();
    }

    private String runMaintenanceCommand(String command) {
        long timeoutMs = "pm trim-caches 999G".equals(command) ? 60000 : 10000;
        if (RootShell.isRootMode()) return RootShell.run(command, timeoutMs);

        // Android 5–10's built-in local ADB is the primary no-Root transport.
        // Android 11+ uses the integrated Wireless ADB bridge; Shizuku remains
        // the compatibility fallback when neither direct transport is ready.
        if (LegacyAdbClient.isConnected()) {
            String result = LegacyAdbClient.execute(command, timeoutMs);
            if (result != null) return result;
        }
        if (AdbCompat.isConnected()) {
            String result = AdbCompat.execute(command, timeoutMs);
            if (result != null) return result;
        }
        return ShizukuCommandClient.execute(command, timeoutMs);
    }

    private void confirmGlobalCacheCleanup() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.clear_global_cache_title)
                .setMessage(R.string.clear_global_cache_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.clear_cache_action, (dialog, which) -> clearGlobalCache())
                .show();
    }

    private void clearGlobalCache() {
        closeAll.setEnabled(false);
        showCleanupScreen(1);
        if (cleanupProgress != null) cleanupProgress.setText(getString(R.string.global_cache_starting));
        new Thread(() -> {
            if (!RootShell.isRootMode() && LegacyAdbClient.isSupported()) {
                // connect(Context) also probes an existing socket and replaces
                // it when adbd restarted while Pavo was closed or backgrounded.
                LegacyAdbClient.connect(this);
            }
            boolean ready = RootShell.isRootMode() || LegacyAdbClient.isConnected()
                    || AdbCompat.isConnected() || ShizukuCommandClient.isConnected();
            if (!ready) {
                runOnUiThread(() -> {
                    dismissCleanupScreen();
                    closeAll.setEnabled(!selectedPackages.isEmpty());
                    status.setText(R.string.global_cache_needs_adb);
                });
                return;
            }
            String result = runMaintenanceCommand("pm trim-caches 999G");
            String normalized = result == null ? "" : result.toLowerCase(java.util.Locale.US);
            boolean accepted = result != null && !normalized.contains("error")
                    && !normalized.contains("exception") && !normalized.contains("denied")
                    && !normalized.contains("unknown command") && !normalized.contains("not found");
            runOnUiThread(() -> {
                dismissCleanupScreen();
                closeAll.setEnabled(!selectedPackages.isEmpty());
                if (!accepted) {
                    status.setText(R.string.global_cache_failed);
                } else {
                    status.setText(R.string.global_cache_requested);
                }
            });
        }, "PavoGlobalCacheCleanup").start();
    }

    private void runAccessibilityFallback(List<String> safe) {
        if (Build.VERSION.SDK_INT >= 24) {
            new AlertDialog.Builder(this).setTitle(tr("ADB local no disponible"))
                    .setMessage(tr("Pavo no pudo conectar con el ADB local. Comprueba que Depuración USB o inalámbrica esté activada y vuelve a intentarlo. Si el fabricante no expone ADB local, Android 7–10 permite usar Shizuku como alternativa sin Root."))
                    .setNegativeButton("CANCELAR", null)
                    .setItems(new CharSequence[]{"OPCIONES DE DESARROLLADOR", "ABRIR SHIZUKU", "USAR ACCESIBILIDAD"},
                            (d, which) -> {
                                if (which == 0) startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                                else if (which == 1) openShizuku();
                                else openAccessibilityFallback(safe);
                            })
                    .show();
            return;
        }
        if (HibernationAccessibilityService.isEnabled(this)) {
            new AlertDialog.Builder(this).setTitle(tr("Cierre mediante Ajustes"))
                    .setMessage(tr("Sin Shizuku, Android obliga a pasar por las pantallas de Ajustes una por una. Esta alternativa no puede ocultar esos cambios ni borrar la caché de otras apps. Para el proceso discreto, conecta Shizuku y vuelve a intentarlo."))
                    .setNegativeButton("CANCELAR", null)
                    .setPositiveButton("CONTINUAR", (d, w) -> {
                        status.setText(tr("Automatizando los ajustes de Android…"));
                        HibernationAccessibilityService.startBatch(this, safe);
                        clearSelection();
                    }).show();
        } else {
            new AlertDialog.Builder(this).setTitle(tr("No hay acceso ADB disponible"))
                    .setMessage(tr("En Android 5/6 Shizuku no está disponible para esta integración. Activa Depuración USB y comprueba si el fabricante permite ADB local; si no, usa el modo Root global o activa la Accesibilidad de Pavo. No se borrarán datos personales."))
                    .setNegativeButton("CANCELAR", null)
                    .setNeutralButton("DEPURACIÓN USB", (d, w) -> startActivity(
                            new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)))
                    .setPositiveButton("ACCESIBILIDAD", (d, w) -> startActivity(
                            new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))).show();
        }
    }

    private void openAccessibilityFallback(List<String> safe) {
        if (HibernationAccessibilityService.isEnabled(this)) {
            status.setText(tr("Automatizando los ajustes de Android…"));
            HibernationAccessibilityService.startBatch(this, safe);
            clearSelection();
        } else {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            status.setText(tr("Activa la Accesibilidad de Pavo y vuelve a pulsar CERRAR TODO."));
        }
    }

    private void openShizuku() {
        Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if (launch != null) startActivity(launch);
        else startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")));
        status.setText(tr("Inicia Shizuku. Al volver al menú principal, pulsa PROBAR ADB LOCAL para conectar el respaldo Shizuku."));
        finish();
    }

    private void showWirelessAdbSetupPrompt() {
        new AlertDialog.Builder(this).setTitle(tr("Activa Depuración inalámbrica"))
                .setMessage(tr("Pavo necesita una sesión ADB autorizada para cerrar aplicaciones sin Root. Activa Depuración inalámbrica y empareja Pavo; si tu Android solo ofrece Depuración USB, comprueba que el fabricante exponga ADB local. No se ha cerrado ninguna aplicación todavía."))
                .setNegativeButton("MÁS TARDE", null)
                .setPositiveButton("CONFIGURAR ADB", (d, w) -> startActivity(new Intent(this, AdbSetupActivity.class)))
                .show();
    }

    private void showCleanupScreen(int total) {
        cleanupDialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setPadding(32, 32, 32, 32);
        panel.setBackgroundColor(0xFF101827);
        cleanupBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        cleanupBar.setIndeterminate(false);
        cleanupBar.setMax(total);
        cleanupBar.setProgress(0);
        panel.addView(cleanupBar, new LinearLayout.LayoutParams(-1, 18));
        TextView title = new TextView(this);
        title.setText(tr("OPTIMIZANDO EL DISPOSITIVO"));
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(18);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 24, 0, 8);
        panel.addView(title);
        cleanupProgress = new TextView(this);
        cleanupProgress.setText(tr("Preparando ") + "0" + tr(" de ") + total + tr(" aplicaciones · ") + "0%");
        cleanupProgress.setTextColor(0xFF9FB4CE);
        cleanupProgress.setGravity(Gravity.CENTER);
        panel.addView(cleanupProgress);
        if (contentRoot != null) contentRoot.setVisibility(View.INVISIBLE);
        cleanupDialog.setContentView(panel);
        cleanupDialog.setCancelable(false);
        cleanupDialog.setCanceledOnTouchOutside(false);
        cleanupDialog.show();
        if (cleanupDialog.getWindow() != null) {
            cleanupDialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFF101827));
            cleanupDialog.getWindow().setLayout(-1, -1);
            cleanupDialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams attributes = cleanupDialog.getWindow().getAttributes();
            attributes.dimAmount = 1.0f;
            cleanupDialog.getWindow().setAttributes(attributes);
        }
    }

    private void dismissCleanupScreen() {
        if (cleanupDialog != null && cleanupDialog.isShowing()) cleanupDialog.dismiss();
        cleanupDialog = null;
        cleanupProgress = null;
        cleanupBar = null;
        if (contentRoot != null) contentRoot.setVisibility(View.VISIBLE);
    }

    private void clearSelection() {
        selectedPackages.clear(); updatingSelection=true;
        for(CheckBox item:appChecks)item.setChecked(false);
        selectAll.setChecked(false); updatingSelection=false; updateCloseButton();
    }
}
