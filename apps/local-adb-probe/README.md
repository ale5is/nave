# Pavo Local ADB Integral Diagnostic 5.2

Standalone Android 5.0+ diagnostic for the TV's own ADB daemon.

## One-connection diagnostic

Press **Ejecutar diagnóstico integral (una conexión)** once. The app opens exactly one TCP socket to 127.0.0.1 on the selected port (default 5555), performs one ADB RSA authentication and one CNXN, then runs all shell channels sequentially over that same authenticated transport. It does not reconnect or repeat authentication.

It gathers device/build/security properties, shell UID and groups, command availability, current display size/density, and rotation settings. It then temporarily changes the logical display size and density by a minimal amount, queries the applied values, restores the original override (or resets to the physical default if no override existed), and verifies the restored state. If a test fails, it attempts restoration again while the same ADB transport remains open. The shell test script also installs an EXIT trap to restore the original value if the script exits unexpectedly.

Every run is saved automatically in the app's private storage and exported to the public `Downloads/Pavo-ADB/` folder. The text file is updated during execution and finalized when the diagnostic ends, so partial results remain available if the process is interrupted. The final report includes the export status and exact path. The latest report is restored into the screen whenever the app is reopened, even after closing the app or rebooting the TV. Each run also receives its own timestamped archive under the app-private `files/adb-reports/` directory; the 20 most recent runs are retained. Android 5.1 uses the legacy external-storage permission model; no runtime permission dialog is required on that version. The report can still be copied to the clipboard. The RSA-2048 identity remains in app-private storage.

## Safety and limits

- Only connects to 127.0.0.1.
- No arbitrary shell input, root escalation, property writes, settings writes, adbd restart, or TCP enablement.
- The only intentional system changes are temporary `wm size` and `wm density` overrides; both are restored and checked before the test completes.
- Keep the app open until the report explicitly says that both original display values were restored and verified. Automatic report saving does not make it possible to restore the display after an abrupt process kill or power loss; the shell EXIT trap is only a best-effort safeguard. Force-closing the app, power loss, or daemon termination can prevent the final verification; the shell EXIT trap provides an additional restoration attempt but cannot guarantee recovery from process termination by the OS.
- ADB shell UID and available commands are reported separately; authentication does not imply root.

Built only by `.github/workflows/local-adb-loopback-probe.yml` on the isolated test branch. Production Pavo Game Booster is not built or modified.
