# Pavo Local ADB Probe 3.0

Standalone diagnostic APK for testing the Android device's own ADB daemon through loopback.

## What it tests

- Runs on Android 5.0 / API 21 and newer.
- Connects only to `127.0.0.1` on the selected port (default 5555).
- Sends the ADB CNXN greeting, handles AUTH_TOKEN, signs the token with a persistent app-generated RSA-2048 identity, and sends the ADB public key if the signature is not yet authorized.
- Waits for the daemon's CNXN response, which confirms successful ADB authentication.
- Keeps the RSA keypair in the app-private files directory; it is not exported.
- Writes the diagnostic transcript to `Download/Pavo-Local-ADB-<timestamp>.txt`. On Android 6+ it asks for storage permission; on Android 5 the install-time permission applies.
- Includes a scan-only button, copy-report button, and a separate read-only shell test button.
- The shell test authenticates again and opens one ADB stream for the fixed command `getprop ro.product.model`; it reads at most 4 KiB, records the output, and closes the stream. It performs no writes or other commands.

## TV test steps

1. Install and open the APK on the TV.
2. Press **Autenticar ADB local**.
3. If Android displays an ADB authorization prompt, review it and accept the Pavo test key.
4. Wait for `CNXN RECIBIDO` / `AUTENTICACIÓN ADB COMPLETADA`.
5. Send the text file from the TV's Downloads folder.

## Safety and limitations

The authentication-only button tests transport authentication and does not open a shell. The separate **Consultar modelo por ADB** button opens one shell stream for the fixed read-only command `getprop ro.product.model`, captures its output, and closes the stream. It does not accept arbitrary commands, change system properties, enable TCP mode, or restart `adbd`. A public key is sent only after the daemon has challenged the client. The private key remains inside this app's private storage.

A successful CNXN proves that an app on the TV can authenticate to its own local ADB daemon. A successful read-only model query additionally proves that an authenticated shell stream can be opened and used. It does not prove root access or that a Shizuku-compatible service can be launched.

## Build

From this directory:

```bash
gradle --no-daemon assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`


Version 3.0 is built by the isolated `local-adb-loopback-probe.yml` workflow; it does not change or build the production app.
