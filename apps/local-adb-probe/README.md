# Pavo Local ADB Probe

Standalone diagnostic APK for testing whether an Android TV can reach its own ADB daemon through loopback.

## What it tests

- Runs on Android 5.0 / API 21 and newer.
- Connects only to `127.0.0.1` on the selected port.
- Scans common candidate ports: 5555, 5556, 5557, 5558, 5037 and 37099.
- Sends the initial ADB `CNXN` greeting and classifies an `AUTH`, `CNXN` or `STLS` response.
- Displays Android release/API/ABI and allows copying the diagnostic report.

## Safety and limitations

This APK does not enable TCP mode, change system properties, restart `adbd`, authenticate an RSA key, start Shizuku, or execute shell commands. It only opens a loopback TCP socket, sends the protocol greeting and closes it.

An `AUTH` response is a positive result: an ADB daemon answered, but authentication is still required. A `CNXN` response means the daemon accepted the initial greeting. An open TCP port without a valid ADB response is not proof of ADB. A refused connection means no listener was found on that port.

A negative result does not prove that local ADB is impossible: the vendor may use another port, disable TCP listening, or restrict loopback access.

## Build

From this directory:

```bash
gradle --no-daemon assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

The GitHub Actions workflow builds and publishes the APK as an artifact named `pavo-local-adb-probe`.

Build verification uses Android Build Tools 35.0.0 explicitly so the checks do not depend on PATH configuration.
