package com.pavo.gamebooster;

import android.annotation.TargetApi;
import android.os.PowerManager;

@TargetApi(29)
final class ThermalApi29 {
    interface Callback {
        void onChanged(int status);
    }

    private ThermalApi29() {}

    static int currentStatus(PowerManager manager) {
        return manager.getCurrentThermalStatus();
    }

    static Object register(PowerManager manager, Callback callback) {
        PowerManager.OnThermalStatusChangedListener listener = callback::onChanged;
        manager.addThermalStatusListener(listener);
        return listener;
    }

    static void unregister(PowerManager manager, Object listener) {
        manager.removeThermalStatusListener((PowerManager.OnThermalStatusChangedListener) listener);
    }
}