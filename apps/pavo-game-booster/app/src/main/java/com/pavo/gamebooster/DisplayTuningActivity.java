package com.pavo.gamebooster;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.net.Uri;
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
import rikka.shizuku.Shizuku;

public class DisplayTuningActivity extends Activity {
    private EditText width, height, density;
    private TextView info, status;
    private Button shizukuButton;
    private android.content.SharedPreferences prefs, backup;
    private IDisplayCommandService shizukuService;
    private boolean shizukuBound;
    private Shizuku.UserServiceArgs shizukuArgs;
    private static final int SHIZUKU_PERMISSION_REQUEST = 7301;
    private final Shizuku.OnBinderReceivedListener binderReceived = this::onShizukuBinderReceived;
    private final Shizuku.OnBinderDeadListener binderDead = () -> {
        shizukuService = null;
        shizukuBound = false;
        updateShizukuButton();
    };
    private final Shizuku.OnRequestPermissionResultListener permissionResult = (requestCode, grantResult) -> {
        if (requestCode != SHIZUKU_PERMISSION_REQUEST) return;
        if (grantResult == PackageManager.PERMISSION_GRANTED) bindShizukuService();
        else status.setText("Shizuku no concedió permiso. No se modificó la pantalla.");
    };
    private final ServiceConnection shizukuConnection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            shizukuService = IDisplayCommandService.Stub.asInterface(binder);
            updateShizukuButton();
            status.setText("Shizuku conectado en modo ADB (UID 2000). Ya puedes aplicar resolución sin root.");
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            shizukuService = null;
            shizukuBound = false;
            updateShizukuButton();
            status.setText("Se perdió la conexión con Shizuku. Vuelve a conectarlo antes de aplicar cambios.");
        }
    };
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

        shizukuButton = new Button(this);
        shizukuButton.setText("CONECTAR SHIZUKU · SIN ROOT");
        shizukuButton.setOnClickListener(v -> connectShizuku());
        root.addView(shizukuButton);
        TextView accessHint = text(12);
        accessHint.setText("Sin root: instala Shizuku y concede permiso a Pavo. En Android 11 o superior puedes iniciarlo desde Depuración inalámbrica sin PC; en Android 6–10 necesitas iniciar ADB desde un ordenador. Debes iniciar Shizuku otra vez después de reiniciar Android. Alternativamente, activa MODO ROOT DE PAVO en la pantalla principal.");
        accessHint.setPadding(0,0,0,12);
        root.addView(accessHint);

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
        note.setText("\nPuedes aplicar sin root usando Shizuku iniciado en modo ADB, o con el modo Root global de Pavo. Android guarda el tamaño aplicado incluso al cerrar Pavo o reiniciar el teléfono. Después de aplicar, tienes 20 segundos para confirmar; si no confirmas, Pavo intentará volver al ajuste anterior. Mantén esta pantalla abierta y Shizuku activo durante esos 20 segundos.");
        note.setTextColor(0xFFFFD18A);
        note.setPadding(0,14,0,0);
        root.addView(note);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        shizukuArgs = new Shizuku.UserServiceArgs(
                new ComponentName(getPackageName(), DisplayCommandService.class.getName()))
                .daemon(false).processNameSuffix("display-command")
                .debuggable(BuildConfig.DEBUG).version(BuildConfig.VERSION_CODE);
        Shizuku.addBinderReceivedListenerSticky(binderReceived);
        Shizuku.addBinderDeadListener(binderDead);
        Shizuku.addRequestPermissionResultListener(permissionResult);
        updateShizukuButton();
        loadBaseline();
        showCurrent();
    }

    private void connectShizuku() {
        if (android.os.Build.VERSION.SDK_INT < 23) {
            status.setText("Shizuku requiere Android 6.0/API 23 o superior.");
            return;
        }
        try {
            if (!Shizuku.pingBinder()) {
                Intent launch = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                if (launch != null) startActivity(launch);
                else startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")));
                status.setText("Abre Shizuku, inicia el servicio con Depuración inalámbrica y vuelve aquí para conectar.");
                return;
            }
            if (Shizuku.isPreV11()) {
                status.setText("Esta versión de Shizuku es demasiado antigua. Actualízala para usar el modo sin root.");
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST);
                status.setText("Esperando que concedas permiso a Pavo desde Shizuku…");
                return;
            }
            bindShizukuService();
        } catch (Throwable error) {
            status.setText("No se pudo conectar con Shizuku: " + error.getClass().getSimpleName());
        }
    }

    private void onShizukuBinderReceived() {
        updateShizukuButton();
        status.setText("Shizuku está activo. Pulsa CONECTAR para autorizar el modo ADB sin root.");
    }

    private void bindShizukuService() {
        try {
            if (Shizuku.getUid() != 2000) {
                status.setText("Shizuku está ejecutándose como Root. Para este modo sin root, reinícialo desde Depuración inalámbrica (UID shell 2000).");
                return;
            }
            if (shizukuService != null) {
                updateShizukuButton();
                status.setText("Shizuku ya está conectado en modo ADB sin root.");
                return;
            }
            if (!shizukuBound) {
                shizukuBound = true;
                Shizuku.bindUserService(shizukuArgs, shizukuConnection);
                status.setText("Conectando el servicio de comandos de pantalla…");
            }
        } catch (Throwable error) {
            shizukuBound = false;
            status.setText("No se pudo iniciar el servicio Shizuku: " + error.getClass().getSimpleName());
        }
    }

    private void updateShizukuButton() {
        if (shizukuButton == null) return;
        shizukuButton.setText(shizukuService != null
                ? "SHIZUKU CONECTADO · ADB SIN ROOT"
                : "CONECTAR SHIZUKU · SIN ROOT");
        shizukuButton.setEnabled(shizukuService == null);
    }

    private String runDisplayCommand(String command, long timeoutMs) {
        if (RootShell.isRootMode()) return RootShell.run(command, timeoutMs);
        IDisplayCommandService service = shizukuService;
        if (service == null) return null;
        try {
            if (!Shizuku.pingBinder() || Shizuku.getUid() != 2000
                    || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return null;
            return service.execute(command, timeoutMs);
        } catch (RemoteException | RuntimeException error) {
            return null;
        }
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceived);
        Shizuku.removeBinderDeadListener(binderDead);
        Shizuku.removeRequestPermissionResultListener(permissionResult);
        if (shizukuBound) {
            try { Shizuku.unbindUserService(shizukuArgs, shizukuConnection, true); }
            catch (Throwable ignored) { }
        }
        super.onDestroy();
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

    private String overrideValue(String dump,String type) {
        Matcher m=Pattern.compile("Override " + type + ":\\s*([0-9]+(?:x[0-9]+)?)").matcher(dump);
        return m.find()?m.group(1):"reset";
    }

    private void restore() {
        if(!backup.getBoolean("saved",false)){status.setText("No hay valores guardados.");return;}
        String s=backup.getString("size","reset"), d=backup.getString("density","reset");
        execute("wm size " + safe(s) + " && wm density " + safe(d), true, false);
    }

    private void resetPhysical() {
        execute("wm size reset && wm density reset", false, true);
    }

    private String safe(String value) {
        if("reset".equals(value)) return "reset";
        return value.matches("[0-9]+(?:x[0-9]+)?")?value:"reset";
    }

    private void execute(String command, boolean clearBackupOnSuccess, boolean captureBackup) {
        status.setText("Aplicando cambios…");
        new Thread(() -> {
            // Snapshot the existing override before changing anything. Keep an
            // unconfirmed snapshot across repeated applies so rollback remains safe.
            if (captureBackup && !(backup.getBoolean("saved", false)
                    && backup.getBoolean("pending_confirmation", false))) {
                String current = runDisplayCommand("wm size; wm density", 5000);
                if (current == null) {
                    runOnUiThread(() -> status.setText("No hay acceso para cambiar la pantalla. Conecta Shizuku en modo ADB sin root o activa MODO ROOT DE PAVO en la pantalla principal. No se modificó nada."));
                    return;
                }
                backup.edit().putBoolean("saved", true).putBoolean("pending_confirmation", false)
                        .putString("size", overrideValue(current, "size"))
                        .putString("density", overrideValue(current, "density")).apply();
            }
            String result=runDisplayCommand(command,9000);
            runOnUiThread(() -> {
                if (result == null) {
                    status.setText("No se pudo aplicar. Comprueba que Shizuku siga activo y autorizado, o activa MODO ROOT DE PAVO. Se conservó el respaldo anterior.");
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
