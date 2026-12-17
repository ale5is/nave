package com.pavo.gamebooster;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.Intent;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.Network;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ext.SdkExtensions;
import android.content.pm.ServiceInfo;
import android.util.Log;
import java.net.InetAddress;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.NetworkInterface;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Handles Pavo's own notification-based wireless ADB pairing flow. */
public final class AdbPairingService extends Service {
    private static final String TAG = "PavoAdbPairing";
    public static final String ACTION_START = "com.pavo.gamebooster.adbpair.START";
    private static final String ACTION_SUBMIT = "com.pavo.gamebooster.adbpair.SUBMIT";
    private static final String ACTION_CANCEL = "com.pavo.gamebooster.adbpair.CANCEL";
    private static final String INPUT_KEY = "pavo_adb_code";
    private static final String CHANNEL = "pavo_adb_pairing";
    private static final int NOTIFICATION_ID = 7410;
    private static final String PAIRING_TYPE = "_adb-tls-pairing._tcp";
    private static final String CONNECT_TYPE = "_adb-tls-connect._tcp";
    private final Handler main = new Handler(Looper.getMainLooper());
    private NsdManager nsd;
    private NsdManager.DiscoveryListener listener;
    private NsdManager.DiscoveryListener connectListener;
    private Object pairingInfoCallback;
    private Object connectInfoCallback;
    private WifiManager.MulticastLock multicastLock;
    private final ArrayDeque<NsdServiceInfo> pairingQueue = new ArrayDeque<>();
    private final ArrayDeque<NsdServiceInfo> connectQueue = new ArrayDeque<>();
    private final Set<String> pairingSeen = new HashSet<>();
    private final Set<String> connectSeen = new HashSet<>();
    private final Map<String, Integer> candidateGenerations = new HashMap<>();
    private final Map<String, Integer> resolveRetryTokens = new HashMap<>();
    private final Map<String, Integer> resolveRetryCounts = new HashMap<>();
    private int nextCandidateGeneration;
    private int nextResolutionToken;
    private int pairingResolutionToken;
    private int connectResolutionToken;
    private int nextResolveRetryToken;
    private List<String> pairingHosts = new ArrayList<>();
    private List<String> connectHosts = new ArrayList<>();
    private boolean foreground, discovering, connectDiscovering, resolving, connectResolving, connecting, pairedThisSession;
    private volatile boolean destroyed;
    private String pendingCode;
    private String pairingServiceKey, connectServiceKey;
    private String pairingResolvingKey, connectResolvingKey;
    private int pairingPort, connectPort;
    private String status = "Buscando el servicio de emparejamiento de Android…";

    public static void start(android.content.Context context) {
        Intent i = new Intent(context, AdbPairingService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i); else context.startService(i);
    }

    @Override public void onCreate() {
        super.onCreate();
        nsd = (NsdManager) getSystemService(NSD_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CHANNEL, "Emparejamiento ADB de Pavo", NotificationManager.IMPORTANCE_DEFAULT);
            c.setDescription("Código de Depuración inalámbrica y estado de conexión.");
            getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        pairedThisSession = pairedThisSession || AdbCompat.isPaired(this);
        if (intent == null || ACTION_START.equals(intent.getAction())) {
            if (!pairedThisSession && pairingHosts.isEmpty() && listener != null) stopPairingDiscovery();
            if (connectHosts.isEmpty() && connectListener != null) stopConnectDiscovery();
        }
        if (!foreground) {
            startForegroundCompat(notification(!pairedThisSession));
            foreground = true;
        }
        if (intent != null && ACTION_SUBMIT.equals(intent.getAction())) {
            Bundle b = RemoteInput.getResultsFromIntent(intent);
            CharSequence raw = b == null ? null : b.getCharSequence(INPUT_KEY);
            String code = raw == null ? "" : raw.toString().trim();
            if (!code.matches("[0-9]{6}")) {
                status = "Código inválido. Introduce los seis dígitos que muestra Android.";
                update(true);
            } else if (pairedThisSession) {
                status = "Pavo ya tiene una identidad emparejada. Buscando el puerto ADB para reconectar…";
                update(false);
            } else if (pairingHosts.isEmpty() || pairingPort == 0) {
                pendingCode = code;
                status = "Código recibido. Esperando el servicio de emparejamiento…";
                update(false);
            } else pair(code);
        }
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            if (connecting) {
                status = "ADB está negociando una conexión activa. Espera a que termine antes de cancelar.";
                update(!pairedThisSession);
            } else stopSelf();
            return START_NOT_STICKY;
        }
        if (!pairedThisSession && listener == null) discoverPairing();
        if (connectListener == null) discoverConnect();
        if ((pairedThisSession || AdbCompat.hasIdentity(this)) && !connectHosts.isEmpty() && connectPort > 0 && !connecting) connect();
        if (pendingCode != null && !pairingHosts.isEmpty() && !connecting) {
            String code = pendingCode; pendingCode = null; pair(code);
        }
        return START_NOT_STICKY;
    }

    private void startForegroundCompat(Notification n) {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTIFICATION_ID, n);
    }

    private Notification notification(boolean input) {
        Intent open = new Intent(this, AdbSetupActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 7412, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setContentTitle("Pavo · Emparejamiento inalámbrico")
                .setContentText(status).setStyle(new Notification.BigTextStyle().bigText(status))
                .setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(content);
        if (input && !connecting) {
            RemoteInput remote = new RemoteInput.Builder(INPUT_KEY).setLabel("Código de seis dígitos").setAllowFreeFormInput(true).build();
            Intent reply = new Intent(this, AdbPairingService.class).setAction(ACTION_SUBMIT);
            int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) replyFlags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent pi = PendingIntent.getService(this, 7411, reply, replyFlags);
            b.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_send, "Introducir código", pi).addRemoteInput(remote).build());
        }
        if (!connecting) {
            Intent cancel = new Intent(this, AdbPairingService.class).setAction(ACTION_CANCEL);
            PendingIntent cancelIntent = PendingIntent.getService(this, 7414, cancel,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancelIntent).build());
        }
        return b.build();
    }

    private void update(boolean input) {
        Notification n = notification(input);
        if (foreground) startForegroundCompat(n); else getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, n);
    }

    private void discoverPairing() { startDiscovery(PAIRING_TYPE, false); }

    private void discoverConnect() { startDiscovery(CONNECT_TYPE, true); }

    private String serviceKey(NsdServiceInfo info) {
        String networkId = "";
        if (Build.VERSION.SDK_INT >= 33
                && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 3) {
            try {
                Network network = info.getNetwork();
                if (network != null) networkId = Long.toString(network.getNetworkHandle());
            } catch (Throwable ignored) {}
        }
        return info.getServiceName() + "|" + info.getServiceType() + "|" + networkId;
    }

    private void startDiscovery(String type, boolean forConnect) {
        if (nsd == null) {
            status = "El servicio mDNS no está disponible en este dispositivo.";
            update(!forConnect && !pairedThisSession);
            return;
        }
        if (forConnect ? connectListener != null : listener != null) return;
        if (!acquireMulticastLock()) {
            status = "No se pudo activar la recepción mDNS en esta red. Pavo seguirá intentando; si no detecta el servicio, usa el modo manual.";
            update(!pairedThisSession);
        }
        final ArrayDeque<NsdServiceInfo> queue = forConnect ? connectQueue : pairingQueue;
        final Set<String> seen = forConnect ? connectSeen : pairingSeen;
        final NsdManager.DiscoveryListener[] holder = new NsdManager.DiscoveryListener[1];
        NsdManager.DiscoveryListener current = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String serviceType) {
                if (!isCurrent(holder[0], forConnect)) return;
                if (forConnect) connectDiscovering = true; else discovering = true;
            }
            @Override public void onServiceFound(NsdServiceInfo info) {
                if (!isCurrent(holder[0], forConnect) || info == null) return;
                String foundType = info.getServiceType();
                String name = info.getServiceName();
                if (foundType == null || !foundType.contains(type) || name == null || !name.startsWith("adb-")) return;
                String key = serviceKey(info);
                if (seen.add(key)) {
                    candidateGenerations.put(key, ++nextCandidateGeneration);
                    queue.add(info);
                    resolveNext(forConnect, holder[0]);
                }
            }
            @Override public void onServiceLost(NsdServiceInfo info) {
                if (!isCurrent(holder[0], forConnect) || info == null) return;
                String key = serviceKey(info);
                if (!key.endsWith("|")) handleServiceLost(key, forConnect, holder[0]);
            }
            @Override public void onDiscoveryStopped(String serviceType) {
                if (!isCurrent(holder[0], forConnect)) return;
                clearDiscovery(forConnect, holder[0]);
            }
            @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                if (!isCurrent(holder[0], forConnect)) return;
                clearDiscovery(forConnect, holder[0]);
                status = "No se pudo buscar el servicio mDNS (" + errorCode + "). Comprueba Depuración inalámbrica y vuelve a intentar.";
                update(!pairedThisSession);
            }
            @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                try { nsd.stopServiceDiscovery(this); } catch (Throwable ignored) {}
                if (isCurrent(holder[0], forConnect)) clearDiscovery(forConnect, holder[0]);
            }
        };
        holder[0] = current;
        if (forConnect) connectListener = current; else listener = current;
        try {
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, current);
        } catch (Throwable error) {
            clearDiscovery(forConnect, current);
            status = "No se pudo iniciar la búsqueda mDNS: " + error.getClass().getSimpleName();
            update(!pairedThisSession);
        }
    }

    private boolean isCurrent(NsdManager.DiscoveryListener candidate, boolean forConnect) {
        return candidate != null && (forConnect ? connectListener == candidate : listener == candidate);
    }

    private void handleServiceLost(String key, boolean forConnect, NsdManager.DiscoveryListener active) {
        if (!isCurrent(active, forConnect)) return;
        Set<String> seen = forConnect ? connectSeen : pairingSeen;
        String serviceKey = forConnect ? connectServiceKey : pairingServiceKey;
        String resolvingKey = forConnect ? connectResolvingKey : pairingResolvingKey;
        boolean activeCandidate = key.equals(serviceKey) || key.equals(resolvingKey);
        if (!seen.contains(key) && !candidateGenerations.containsKey(key)
                && !key.equals(serviceKey) && !key.equals(resolvingKey)) return;
        ArrayDeque<NsdServiceInfo> queue = forConnect ? connectQueue : pairingQueue;
        queue.removeIf(candidate -> key.equals(serviceKey(candidate)));
        seen.remove(key);
        candidateGenerations.remove(key);
        resolveRetryTokens.remove(key);
        resolveRetryCounts.remove(key);
        if (forConnect) {
            if (key.equals(connectServiceKey)) { connectHosts.clear(); connectPort = 0; connectServiceKey = null; }
            if (key.equals(connectResolvingKey)) { connectResolving = false; connectResolutionToken = 0; connectResolvingKey = null; }
        } else {
            if (key.equals(pairingServiceKey)) { pairingHosts.clear(); pairingPort = 0; pairingServiceKey = null; }
            if (key.equals(pairingResolvingKey)) { resolving = false; pairingResolutionToken = 0; pairingResolvingKey = null; }
        }
        if (activeCandidate) unregisterInfoCallback(forConnect);
        resolveNext(forConnect, active);
    }

    private void clearDiscovery(boolean forConnect, NsdManager.DiscoveryListener candidate) {
        if (!isCurrent(candidate, forConnect)) return;
        if (forConnect) {
            connectListener = null; connectDiscovering = false; connectResolving = false; connectResolutionToken = 0; connectResolvingKey = null; connectQueue.clear();
            unregisterInfoCallback(true);
            for (String key : connectSeen) { candidateGenerations.remove(key); resolveRetryTokens.remove(key); resolveRetryCounts.remove(key); }
            connectSeen.clear();
        } else {
            listener = null; discovering = false; resolving = false; pairingResolutionToken = 0; pairingResolvingKey = null; pairingQueue.clear();
            unregisterInfoCallback(false);
            for (String key : pairingSeen) { candidateGenerations.remove(key); resolveRetryTokens.remove(key); resolveRetryCounts.remove(key); }
            pairingSeen.clear();
        }
        releaseMulticastLockIfIdle();
    }

    private void resolveNext(boolean forConnect, NsdManager.DiscoveryListener active) {
        if (!isCurrent(active, forConnect)) return;
        if (forConnect ? (!connectHosts.isEmpty() && connectPort > 0)
                : (!pairingHosts.isEmpty() && pairingPort > 0)) return;
        ArrayDeque<NsdServiceInfo> queue = forConnect ? connectQueue : pairingQueue;
        if (forConnect ? connectResolving : resolving) return;
        NsdServiceInfo candidate = queue.poll();
        if (candidate == null) return;
        String candidateKey = serviceKey(candidate);
        Integer candidateGeneration = candidateGenerations.get(candidateKey);
        if (candidateGeneration == null) { resolveNext(forConnect, active); return; }
        int resolutionToken = ++nextResolutionToken;
        if (forConnect) { connectResolutionToken = resolutionToken; connectResolvingKey = candidateKey; }
        else { pairingResolutionToken = resolutionToken; pairingResolvingKey = candidateKey; }
        if (forConnect) connectResolving = true; else resolving = true;
        main.postDelayed(() -> {
            if (!isCurrent(active, forConnect)) return;
            int activeToken = forConnect ? connectResolutionToken : pairingResolutionToken;
            boolean stillResolving = forConnect ? connectResolving : resolving;
            if (activeToken != resolutionToken || !stillResolving) return;
            Object callback = forConnect ? connectInfoCallback : pairingInfoCallback;
            boolean unregisterRequested = unregisterInfoCallback(forConnect);
            // Live NSD callbacks report onServiceInfoCallbackUnregistered;
            // wait for that acknowledgement before scheduling another one.
            if (!supportsLiveServiceInfo() || callback == null) {
                handleResolveFailure(candidate, forConnect, active, candidateKey, candidateGeneration, resolutionToken);
            } else if (!unregisterRequested) {
                restoreInfoCallback(forConnect, callback);
                scheduleInfoCallbackUnregisterRetry(candidate, forConnect, active, candidateKey,
                        candidateGeneration, resolutionToken, callback, 1);
            }
        }, 10000);
        try {
            if (supportsLiveServiceInfo()) {
                NsdManager.ServiceInfoCallback callback = new NsdManager.ServiceInfoCallback() {
                    private boolean resolvedOnce;
                    private boolean abandoned;
                    private boolean advanceAfterUnregister;
                    @Override public void onServiceUpdated(NsdServiceInfo info) {
                        if (abandoned) return;
                        if (!isCurrent(active, forConnect)
                                || !isCandidateCurrent(candidateKey, candidateGeneration,
                                    forConnect ? connectSeen : pairingSeen)) return;
                        if (!resolvedOnce) {
                            if ((forConnect ? connectResolutionToken : pairingResolutionToken) != resolutionToken) return;
                            resolvedOnce = true;
                            if (!handleResolvedCandidate(candidate, forConnect, active, candidateKey, candidateGeneration, resolutionToken, info)) {
                                if (isCandidateCurrent(candidateKey, candidateGeneration,
                                        forConnect ? connectSeen : pairingSeen)
                                        && shouldRetryLoopbackProbe(info)) {
                                    // Keep this live callback registered; retry only
                                    // the loopback bind probe using the latest snapshot.
                                    scheduleUpdatedProbeRetry(info, forConnect, active, candidateKey, candidateGeneration);
                                } else {
                                    // Permanent/non-local candidate: release this
                                    // callback, then advance only after Android ACKs.
                                    abandoned = true;
                                    advanceAfterUnregister = true;
                                    boolean unregisterRequested = unregisterInfoCallback(forConnect);
                                    if (!unregisterRequested) {
                                        if (forConnect) connectInfoCallback = this; else pairingInfoCallback = this;
                                        abandoned = false;
                                        scheduleInfoCallbackUnregisterRetry(candidate, forConnect, active,
                                                candidateKey, candidateGeneration, 0, this, 1);
                                    }
                                }
                            }
                        } else {
                            handleUpdatedCandidate(candidateKey, forConnect, active, candidateGeneration, info);
                        }
                    }
                    @Override public void onServiceInfoCallbackRegistrationFailed(int errorCode) {
                        if (resolvedOnce) return;
                        clearInfoCallbackIfSame(forConnect, this);
                        handleResolveFailure(candidate, forConnect, active, candidateKey, candidateGeneration, resolutionToken);
                    }
                    @Override public void onServiceInfoCallbackUnregistered() {
                        clearInfoCallbackIfSame(forConnect, this);
                        if (!resolvedOnce) {
                            handleResolveFailure(candidate, forConnect, active, candidateKey, candidateGeneration, resolutionToken);
                        } else if (advanceAfterUnregister && isCurrent(active, forConnect)
                                && isCandidateCurrent(candidateKey, candidateGeneration,
                                    forConnect ? connectSeen : pairingSeen)) {
                            resolveNext(forConnect, active);
                        } else if (!abandoned && isCurrent(active, forConnect)
                                && isCandidateCurrent(candidateKey, candidateGeneration,
                                    forConnect ? connectSeen : pairingSeen)) {
                            if (candidateKey.endsWith("|")) return;
                            if (forConnect && candidateKey.equals(connectServiceKey)) {
                                connectHosts.clear(); connectPort = 0; connectServiceKey = null;
                            } else if (!forConnect && candidateKey.equals(pairingServiceKey)) {
                                pairingHosts.clear(); pairingPort = 0; pairingServiceKey = null;
                            }
                            scheduleResolveRetry(candidate, forConnect, active, candidateKey, candidateGeneration,
                                    forConnect ? connectSeen : pairingSeen,
                                    forConnect ? connectQueue : pairingQueue);
                        }
                    }
                    @Override public void onServiceLost() {
                        clearInfoCallbackIfSame(forConnect, this);
                        if (!candidateKey.endsWith("|")) handleServiceLost(candidateKey, forConnect, active);
                    }
                };
                if (forConnect) connectInfoCallback = callback; else pairingInfoCallback = callback;
                nsd.registerServiceInfoCallback(candidate, command -> main.post(command), callback);
            } else {
                nsd.resolveService(candidate, new NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(NsdServiceInfo info, int errorCode) {
                        handleResolveFailure(candidate, forConnect, active, candidateKey, candidateGeneration, resolutionToken);
                    }
                    @Override public void onServiceResolved(NsdServiceInfo info) {
                        handleResolvedCandidate(candidate, forConnect, active, candidateKey, candidateGeneration, resolutionToken, info);
                    }
                });
            }
        } catch (Throwable error) {
            Object callback = forConnect ? connectInfoCallback : pairingInfoCallback;
            boolean unregisterRequested = unregisterInfoCallback(forConnect);
            if (!supportsLiveServiceInfo() || callback == null || !unregisterRequested) {
                handleResolveFailure(candidate, forConnect, active, candidateKey, candidateGeneration, resolutionToken);
            }
        }
    }

    private boolean supportsLiveServiceInfo() {
        return Build.VERSION.SDK_INT >= 33
                && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 22;
    }

    private void clearInfoCallbackIfSame(boolean forConnect, Object callback) {
        if (forConnect && connectInfoCallback == callback) connectInfoCallback = null;
        else if (!forConnect && pairingInfoCallback == callback) pairingInfoCallback = null;
    }

    private void handleResolveFailure(NsdServiceInfo candidate, boolean forConnect,
                                      NsdManager.DiscoveryListener active, String key,
                                      int generation, int resolutionToken) {
        if (!isCurrent(active, forConnect)
                || (forConnect ? connectResolutionToken : pairingResolutionToken) != resolutionToken) return;
        if (forConnect) { connectResolving = false; connectResolutionToken = 0; }
        else { resolving = false; pairingResolutionToken = 0; }
        if (forConnect) connectResolvingKey = null; else pairingResolvingKey = null;
        Set<String> seen = forConnect ? connectSeen : pairingSeen;
        ArrayDeque<NsdServiceInfo> pending = forConnect ? connectQueue : pairingQueue;
        if (!isCandidateCurrent(key, generation, seen)) {
            resolveNext(forConnect, active);
            return;
        }
        resolveNext(forConnect, active);
        scheduleResolveRetry(candidate, forConnect, active, key, generation, seen, pending);
    }

    private boolean handleResolvedCandidate(NsdServiceInfo candidate, boolean forConnect,
                                            NsdManager.DiscoveryListener active, String key,
                                            int generation, int resolutionToken, NsdServiceInfo info) {
        if (!isCurrent(active, forConnect)
                || (forConnect ? connectResolutionToken : pairingResolutionToken) != resolutionToken) return false;
        if (forConnect) { connectResolving = false; connectResolutionToken = 0; }
        else { resolving = false; pairingResolutionToken = 0; }
        if (forConnect) connectResolvingKey = null; else pairingResolvingKey = null;
        Set<String> seen = forConnect ? connectSeen : pairingSeen;
        if (!isCandidateCurrent(key, generation, seen)) {
            if (!supportsLiveServiceInfo()) resolveNext(forConnect, active);
            return false;
        }
        int port = info.getPort();
        List<String> hosts = adbLoopbackHosts(info, port);
        if (hosts.isEmpty() || port < 1 || port > 65535) {
            if (!supportsLiveServiceInfo()) {
                resolveNext(forConnect, active);
                if (shouldRetryLoopbackProbe(info)) {
                    scheduleResolveRetry(candidate, forConnect, active, key, generation, seen,
                            forConnect ? connectQueue : pairingQueue);
                }
            }
            return false;
        }
        resolveRetryTokens.remove(key);
        resolveRetryCounts.remove(key);
        if (forConnect) {
            connectHosts = hosts; connectPort = port; connectServiceKey = key;
            if (pairedThisSession || AdbCompat.hasIdentity(AdbPairingService.this)) connect();
        } else {
            pairingHosts = hosts; pairingPort = port; pairingServiceKey = key;
            status = "Servicio de emparejamiento detectado. Introduce el código de seis dígitos en esta notificación.";
            update(true);
            if (pendingCode != null && !connecting) { String code = pendingCode; pendingCode = null; pair(code); }
        }
        return true;
    }

    private void handleUpdatedCandidate(String key, boolean forConnect,
                                        NsdManager.DiscoveryListener active, int generation,
                                        NsdServiceInfo info) {
        if (!isCurrent(active, forConnect)
                || !isCandidateCurrent(key, generation, forConnect ? connectSeen : pairingSeen)) return;
        int port = info.getPort();
        List<String> hosts = adbLoopbackHosts(info, port);
        if (hosts.isEmpty() || port < 1 || port > 65535) {
            if (forConnect && key.equals(connectServiceKey)) {
                connectHosts.clear(); connectPort = 0; connectServiceKey = null;
            } else if (!forConnect && key.equals(pairingServiceKey)) {
                pairingHosts.clear(); pairingPort = 0; pairingServiceKey = null;
            }
            if (supportsLiveServiceInfo() && shouldRetryLoopbackProbe(info)) {
                scheduleUpdatedProbeRetry(info, forConnect, active, key, generation);
            } else if (!supportsLiveServiceInfo() && shouldRetryLoopbackProbe(info)) {
                scheduleResolveRetry(info, forConnect, active, key, generation,
                        forConnect ? connectSeen : pairingSeen,
                        forConnect ? connectQueue : pairingQueue);
            }
            return;
        }
        resolveRetryTokens.remove(key);
        resolveRetryCounts.remove(key);
        if (forConnect) {
            connectHosts = hosts;
            connectPort = port;
            connectServiceKey = key;
            if ((pairedThisSession || AdbCompat.hasIdentity(AdbPairingService.this)) && !connecting) connect();
        } else {
            pairingHosts = hosts;
            pairingPort = port;
            pairingServiceKey = key;
            if (pendingCode != null && !connecting) { String code = pendingCode; pendingCode = null; pair(code); }
        }
    }

    private boolean isCandidateCurrent(String key, int generation, Set<String> seen) {
        Integer current = candidateGenerations.get(key);
        return seen.contains(key) && current != null && current == generation;
    }

    /** A valid local mDNS record whose loopback listener is not up yet is transient. */
    private boolean shouldRetryLoopbackProbe(NsdServiceInfo info) {
        int port = info.getPort();
        return port >= 1 && port <= 65535 && !localHosts(info).isEmpty();
    }

    private void scheduleResolveRetry(NsdServiceInfo candidate, boolean forConnect,
                                      NsdManager.DiscoveryListener active, String key, int generation,
                                      Set<String> seen, ArrayDeque<NsdServiceInfo> pending) {
        if (!isCandidateCurrent(key, generation, seen)) return;
        // Keep retrying this still-advertised local service with capped
        // backoff. ADB can restart its listener without changing the mDNS
        // instance, so dropping the candidate after three probes strands it.
        int attempts = Math.min(5, resolveRetryCounts.getOrDefault(key, 0) + 1);
        resolveRetryCounts.put(key, attempts);
        int retryToken = ++nextResolveRetryToken;
        resolveRetryTokens.put(key, retryToken);
        long retryDelayMs = Math.min(15000L, 1200L << (attempts - 1));
        main.postDelayed(() -> {
            Integer activeToken = resolveRetryTokens.get(key);
            if (!isCurrent(active, forConnect) || !isCandidateCurrent(key, generation, seen)
                    || activeToken == null || activeToken != retryToken) return;
            resolveRetryTokens.remove(key);
            pending.add(candidate);
            resolveNext(forConnect, active);
        }, retryDelayMs);
    }

    /** Re-probe a live NSD snapshot without registering a second callback. */
    private void scheduleUpdatedProbeRetry(NsdServiceInfo info, boolean forConnect,
                                           NsdManager.DiscoveryListener active, String key,
                                           int generation) {
        Set<String> seen = forConnect ? connectSeen : pairingSeen;
        if (!isCurrent(active, forConnect) || !isCandidateCurrent(key, generation, seen)) return;
        int attempts = Math.min(5, resolveRetryCounts.getOrDefault(key, 0) + 1);
        resolveRetryCounts.put(key, attempts);
        int retryToken = ++nextResolveRetryToken;
        resolveRetryTokens.put(key, retryToken);
        long retryDelayMs = Math.min(15000L, 1200L << (attempts - 1));
        main.postDelayed(() -> {
            Integer activeToken = resolveRetryTokens.get(key);
            if (!isCurrent(active, forConnect) || !isCandidateCurrent(key, generation, seen)
                    || activeToken == null || activeToken != retryToken) return;
            resolveRetryTokens.remove(key);
            handleUpdatedCandidate(key, forConnect, active, generation, info);
        }, retryDelayMs);
    }

    private boolean acquireMulticastLock() {
        if (Build.VERSION.SDK_INT >= 33
                && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 7) return true;
        if (multicastLock != null && multicastLock.isHeld()) return true;
        WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wifi == null) return false;
        multicastLock = wifi.createMulticastLock("PavoAdbPairingDiscovery");
        multicastLock.setReferenceCounted(false);
        try { multicastLock.acquire(); return true; }
        catch (Throwable error) { multicastLock = null; return false; }
    }

    private void releaseMulticastLockIfIdle() {
        if (listener != null || connectListener != null) return;
        WifiManager.MulticastLock lock = multicastLock;
        multicastLock = null;
        if (lock != null) { try { if (lock.isHeld()) lock.release(); } catch (Throwable ignored) {} }
    }

    private boolean unregisterInfoCallback(boolean forConnect) {
        Object callback = forConnect ? connectInfoCallback : pairingInfoCallback;
        if (forConnect) connectInfoCallback = null; else pairingInfoCallback = null;
        if (callback == null || nsd == null) return false;
        try {
            nsd.unregisterServiceInfoCallback((NsdManager.ServiceInfoCallback) callback);
            return true;
        } catch (Throwable error) {
            Log.w(TAG, "Could not unregister NSD service-info callback", error);
            return false;
        }
    }

    private void restoreInfoCallback(boolean forConnect, Object callback) {
        if (forConnect) connectInfoCallback = callback; else pairingInfoCallback = callback;
    }

    /** Retry unregistering the same live callback; never register a duplicate while it is active. */
    private void scheduleInfoCallbackUnregisterRetry(NsdServiceInfo candidate, boolean forConnect,
                                                     NsdManager.DiscoveryListener active, String key,
                                                     int generation, int resolutionToken,
                                                     Object callback, int attempts) {
        int retryToken = ++nextResolveRetryToken;
        resolveRetryTokens.put(key, retryToken);
        long retryDelayMs = Math.min(15000L, 1200L << (Math.min(5, attempts) - 1));
        main.postDelayed(() -> {
            Integer activeRetry = resolveRetryTokens.get(key);
            int activeResolution = forConnect ? connectResolutionToken : pairingResolutionToken;
            Object currentCallback = forConnect ? connectInfoCallback : pairingInfoCallback;
            if (!isCurrent(active, forConnect) || !isCandidateCurrent(key, generation,
                    forConnect ? connectSeen : pairingSeen)
                    || activeRetry == null || activeRetry != retryToken
                    || activeResolution != resolutionToken || currentCallback != callback) return;
            resolveRetryTokens.remove(key);
            if (unregisterInfoCallback(forConnect)) return;
            restoreInfoCallback(forConnect, callback);
            scheduleInfoCallbackUnregisterRetry(candidate, forConnect, active, key, generation,
                    resolutionToken, callback, Math.min(5, attempts + 1));
        }, retryDelayMs);
    }

    private void pair(String code) {
        if (connecting || pairingHosts.isEmpty() || pairingPort == 0) return;
        connecting = true;
        final List<String> hosts = new ArrayList<>(pairingHosts);
        final int port = pairingPort;
        status = "Emparejando este dispositivo con ADB inalámbrico…";
        update(false);
        new Thread(() -> {
            String error = "No se encontró una dirección local válida para emparejar.";
            for (String host : hosts) {
                error = AdbCompat.pair(this, host, port, code);
                if (error == null) break;
            }
            final String result = error;
            main.post(() -> {
                if (destroyed) return;
                connecting = false;
                if (result != null) {
                    status = "No se pudo emparejar: " + result + ". Vuelve a introducir el código.";
                    update(true);
                    if (pairingServiceKey != null && pairingServiceKey.endsWith("|")) {
                        pairingHosts.clear(); pairingPort = 0; pairingServiceKey = null;
                        stopPairingDiscovery();
                        discoverPairing();
                    }
                    return;
                }
                pairedThisSession = true;
                pairingHosts.clear();
                pairingPort = 0;
                stopPairingDiscovery();
                status = "Emparejamiento correcto. Conectando al servicio ADB…";
                update(false);
                // The connect service may already have been resolved while the
                // pairing dialog was open. Do not reuse that pre-pair endpoint:
                // discard it and resolve a fresh _adb-tls-connect announcement.
                connectHosts.clear();
                connectPort = 0;
                connectServiceKey = null;
                stopConnectDiscovery();
                main.postDelayed(() -> {
                    if (!destroyed && (connectListener == null)) discoverConnect();
                }, 350);
            });
        }, "PavoAdbNotificationPairing").start();
    }

    private void connect() {
        if (connecting || connectHosts.isEmpty() || connectPort == 0) return;
        connecting = true;
        status = "Conectando y verificando UID shell 2000…";
        update(false);
        final List<String> hosts = new ArrayList<>(connectHosts);
        final int port = connectPort;
        final String serviceKey = connectServiceKey;
        new Thread(() -> {
            String error = "No se encontró una dirección local válida para conectar.";
            String failedHost = hosts.get(0);
            for (String host : hosts) {
                failedHost = host;
                error = AdbCompat.connect(this, host, port);
                if (error == null) break;
            }
            final String result = error;
            final String endpointHost = failedHost;
            main.post(() -> {
                if (destroyed) return;
                connecting = false;
                if (result != null) {
                    // A live NSD callback may have supplied a newer port while
                    // this socket attempt was in flight. Never discard that
                    // newer endpoint because an older snapshot was refused.
                    if (connectPort != port || !Objects.equals(connectServiceKey, serviceKey)) {
                        status = "El anuncio ADB cambió durante la conexión; probando el endpoint actualizado…";
                        update(false);
                        if (!connectHosts.isEmpty() && connectPort > 0) connect();
                        return;
                    }
                    status = "Emparejado, pero no se pudo conectar a " + endpointHost + ":" + port
                            + ": " + result + ". Pavo volverá a descubrir el puerto ADB.";
                    update(!pairedThisSession);
                    // Never retry a refused TCP endpoint from the same NSD
                    // snapshot. Invalidate it immediately and ask mDNS for a
                    // fresh SRV/address record; the session port is dynamic.
                    connectHosts.clear();
                    connectPort = 0;
                    connectServiceKey = null;
                    stopConnectDiscovery();
                    main.postDelayed(() -> {
                        if (!destroyed && connectListener == null) discoverConnect();
                    }, 1200);
                    return;
                }
                pairedThisSession = true;
                status = "Pavo conectado a ADB inalámbrico (UID shell 2000). Ya puedes volver a Pavo.";
                stopDiscovery();
                update(false);
                stopForeground(false);
                foreground = false;
                stopSelf();
            });
        }, "PavoAdbAutoConnect").start();
    }

    private List<String> localHosts(NsdServiceInfo info) {
        List<InetAddress> addresses = new ArrayList<>();
        boolean supportsAddressList = Build.VERSION.SDK_INT >= 33
                && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 7;
        if (supportsAddressList) {
            try { addresses.addAll(info.getHostAddresses()); } catch (Throwable ignored) {}
        }
        if (addresses.isEmpty()) {
            try { InetAddress single = info.getHost(); if (single != null) addresses.add(single); } catch (Throwable ignored) {}
        }
        addresses.sort((a, b) -> addressRank(a) - addressRank(b));
        List<String> hosts = new ArrayList<>();
        for (InetAddress address : addresses) {
            if (isLocalAddress(address)) {
                String host = address.getHostAddress();
                if (host != null && !hosts.contains(host)) hosts.add(host);
            }
        }
        return hosts;
    }

    /*
     * Adapted from Shizuku's AdbMdns (Apache-2.0; Copyright Shizuku contributors).
     * Modified by Pavo contributors to fit the existing NSD service lifecycle.
     * Accept an mDNS service only
     * when its resolved address belongs to this device AND the advertised
     * port is already occupied on 127.0.0.1. Pairing and the ADB session both
     * connect to that loopback endpoint; the advertised LAN address is only
     * evidence that the DNS-SD record belongs to this device, not a socket
     * destination. This avoids connecting to a stale/remote SRV address.
     */
    private List<String> adbLoopbackHosts(NsdServiceInfo info, int port) {
        if (port < 1 || port > 65535) {
            Log.w(TAG, "Rejecting mDNS service with invalid port=" + port);
            return Collections.emptyList();
        }
        List<String> advertisedLocalHosts = localHosts(info);
        if (advertisedLocalHosts.isEmpty()) {
            Log.w(TAG, "Rejecting non-local mDNS service name=" + info.getServiceName()
                    + " type=" + info.getServiceType() + " port=" + port);
            return Collections.emptyList();
        }
        boolean occupied = AdbEndpointProbe.isLoopbackPortOccupied(port);
        Log.i(TAG, "mDNS service=" + info.getServiceName() + " type=" + info.getServiceType()
                + " port=" + port + " localHosts=" + advertisedLocalHosts
                + " loopbackListening=" + occupied);
        if (!occupied) return Collections.emptyList();
        List<String> loopback = new ArrayList<>(1);
        loopback.add("127.0.0.1");
        return loopback;
    }

    private int addressRank(InetAddress address) {
        if (address instanceof Inet4Address) return 0;
        if (address instanceof Inet6Address && !address.isLinkLocalAddress()) return 1;
        if (address instanceof Inet6Address) return 2;
        return 3;
    }

    private boolean isLocalAddress(InetAddress address) {
        if (address.isLoopbackAddress()) return false;
        try {
            Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            if (all == null) return false;
            for (NetworkInterface network : Collections.list(all)) {
                for (InetAddress local : Collections.list(network.getInetAddresses())) {
                    if (!java.util.Arrays.equals(local.getAddress(), address.getAddress())) continue;
                    if (address instanceof Inet6Address && address.isLinkLocalAddress()) {
                        Inet6Address v6 = (Inet6Address) address;
                        NetworkInterface scope = v6.getScopedInterface();
                        if (scope != null && !scope.equals(network)) continue;
                        if (v6.getScopeId() > 0 && v6.getScopeId() != network.getIndex()) continue;
                        if (scope == null && v6.getScopeId() == 0) continue;
                    }
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void stopPairingDiscovery() {
        NsdManager.DiscoveryListener current = listener;
        listener = null;
        discovering = false;
        resolving = false; pairingResolutionToken = 0; pairingResolvingKey = null;
        unregisterInfoCallback(false);
        pairingQueue.clear();
        for (String key : pairingSeen) { candidateGenerations.remove(key); resolveRetryTokens.remove(key); resolveRetryCounts.remove(key); }
        pairingSeen.clear();
        if (current != null && nsd != null) { try { nsd.stopServiceDiscovery(current); } catch (Throwable ignored) {} }
        releaseMulticastLockIfIdle();
    }

    private void stopConnectDiscovery() {
        NsdManager.DiscoveryListener current = connectListener;
        connectListener = null;
        connectDiscovering = false;
        connectResolving = false; connectResolutionToken = 0; connectResolvingKey = null;
        unregisterInfoCallback(true);
        connectQueue.clear();
        for (String key : connectSeen) { candidateGenerations.remove(key); resolveRetryTokens.remove(key); resolveRetryCounts.remove(key); }
        connectSeen.clear();
        if (current != null && nsd != null) { try { nsd.stopServiceDiscovery(current); } catch (Throwable ignored) {} }
        releaseMulticastLockIfIdle();
    }

    private void stopDiscovery() {
        stopPairingDiscovery();
        stopConnectDiscovery();
        releaseMulticastLockIfIdle();
    }

    @Override public void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        stopDiscovery();
        getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
