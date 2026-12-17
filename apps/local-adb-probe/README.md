# Pavo Local ADB Integral Diagnostic 4.0

Standalone Android 5.0+ diagnostic for determining what the TV's own ADB daemon permits to an app running on that same TV.

## One-button diagnostic

The app connects only to `127.0.0.1` on the selected port (default 5555). A single **Ejecutar diagnóstico integral** action performs:

1. TCP connection and ADB CNXN greeting.
2. ADB AUTH_TOKEN challenge, SHA1withRSA signature, and public-key authorization when needed. The RSA-2048 identity persists in app-private storage.
3. ADB CNXN/session confirmation.
4. Read-only shell queries for model, product/device, manufacturer, Android release/API, build fingerprint/type, security/debug properties, ADB TCP properties, effective shell identity (`id`), command availability, current `wm size`, current `wm density`, and rotation settings.
5. Two additional authenticated connections to check key persistence, reconnection, and repeated model/identity queries.
6. A complete transcript saved as `Download/Pavo-Local-ADB-<timestamp>.txt`, with copy-to-clipboard fallback.

The app supports Android 5.0 / API 21 and newer. On Android 6+ it requests storage permission to save the report.

## Safety boundaries

Every shell command is fixed in the app and read-only. The diagnostic does **not** run arbitrary user input, use `wm size <value>`, use `wm density <value>`, write settings, change properties, enable TCP ADB, restart `adbd`, or attempt root escalation. The private RSA key is never exported.

ADB authentication, shell availability, and effective privileges are reported separately. A successful ADB session does not imply root. The reported current resolution/density and `id` are observational only; this diagnostic does not attempt privileged write operations.

## Run on the TV

1. Install and open the APK.
2. Leave the port at 5555 unless the earlier port scan established another local ADB port.
3. Press **Ejecutar diagnóstico integral** once.
4. If the TV shows an ADB authorization prompt, accept the Pavo diagnostic key.
5. Wait for all three sessions to finish, then share the report from Downloads or use **Copiar informe**.

## Build

Built only by `.github/workflows/local-adb-loopback-probe.yml`; this workflow does not build or modify the production Pavo Game Booster app.
