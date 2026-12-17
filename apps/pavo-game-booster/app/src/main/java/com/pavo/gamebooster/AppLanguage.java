package com.pavo.gamebooster;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import java.util.Locale;

/** Stores and applies the language selected by the user, including on Android 5. */
public final class AppLanguage {
    private AppLanguage() {}

    public static String get(Context context) {
        return context.getSharedPreferences("pavo_settings", Context.MODE_PRIVATE)
                .getString("language", "es");
    }

    public static Context wrap(Context context) {
        String code = get(context);
        Locale locale;
        if ("pt".equals(code)) locale = new Locale("pt", "BR");
        else if ("fr".equals(code)) locale = Locale.FRENCH;
        else if ("en".equals(code)) locale = Locale.ENGLISH;
        else locale = new Locale("es");
        Locale.setDefault(locale);
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        if (Build.VERSION.SDK_INT >= 17) configuration.setLocale(locale);
        else configuration.locale = locale;
        return context.createConfigurationContext(configuration);
    }

    public static void set(Context context, String code) {
        context.getSharedPreferences("pavo_settings", Context.MODE_PRIVATE).edit()
                .putString("language", code).apply();
    }
}
