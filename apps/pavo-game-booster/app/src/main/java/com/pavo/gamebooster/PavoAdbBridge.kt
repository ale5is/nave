package com.pavo.gamebooster

import android.content.Context
import android.os.Build
import android.util.Log
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * On-device ADB client for Android 11+ Wireless debugging.
 * Commands run directly through adbd as UID 2000; no Shizuku manager/server app is needed.
 */
object PavoAdbBridge {
    private const val TAG = "PavoAdbBridge"
    private const val LOOPBACK = "127.0.0.1"
    private const val IDENTITY_DIR = "adb-identity"
    private const val CERT_FILE = "adb-cert.pem"
    private const val KEY_FILE = "adb-private-key.pem"
    private const val PAIRING_PREFS = "pavo_adb_pairing"
    private const val PAIRING_CONFIRMED = "pairing_confirmed"
    private const val IDENTITY_VALIDITY_MS = 315360000000L // 10 years
    private val lock = Any()
    @Volatile private var connection: Kadb? = null

    private val displayCommand = Regex("wm (?:size|density) (?:reset|[0-9]+(?:x[0-9]+)?)")
    private val appMaintenanceCommand = Regex(
        "(?:am force-stop --user current|pm clear --user current --cache-only) [A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"
    )
    private val latencyCommand = Regex("dumpsys SurfaceFlinger --latency '[A-Za-z0-9_./:@#()\\[\\] +,=%-]{1,300}'")
    private val fpsCommands = setOf(
        "dumpsys window windows",
        "dumpsys activity activities",
        "dumpsys SurfaceFlinger --timestats -clear -enable",
        "dumpsys SurfaceFlinger --timestats -disable",
        "dumpsys SurfaceFlinger --timestats -dump",
        "dumpsys SurfaceFlinger --list"
    )

    @JvmStatic fun isSupported(): Boolean = Build.VERSION.SDK_INT >= 30

    @JvmStatic fun isConnected(): Boolean = connection != null

    @JvmStatic fun isPaired(context: Context): Boolean {
        return identityFilesExist(context) && context.applicationContext
            .getSharedPreferences(PAIRING_PREFS, Context.MODE_PRIVATE)
            .getBoolean(PAIRING_CONFIRMED, false)
    }

    @JvmStatic fun hasIdentity(context: Context): Boolean = identityFilesExist(context)

    /** Pair once using the six-digit code shown by Android Wireless debugging. */
    @JvmStatic fun pair(context: Context, pairingPort: Int, code: String): String? {
        return pair(context, LOOPBACK, pairingPort, code)
    }

    /** Pair against the local endpoint discovered through Android NSD. */
    @JvmStatic fun pair(context: Context, host: String, pairingPort: Int, code: String): String? {
        if (!isSupported()) return "La conexión ADB integrada requiere Android 11 o superior."
        if (!isSafeHost(host) || pairingPort !in 1..65535 || !code.matches(Regex("[0-9]{6}"))) {
            return "Puerto o código de emparejamiento inválido. El código debe tener seis dígitos."
        }
        var generatedIdentity = false
        return try {
            synchronized(lock) {
                restoreIdentity(context)
                if (!identityFilesExist(context)) {
                    KadbCert.get(notAfter = System.currentTimeMillis() + IDENTITY_VALIDITY_MS)
                    persistIdentity(context)
                    generatedIdentity = true
                }
                Log.i(TAG, "Pairing with local Wireless ADB endpoint 127.0.0.1:$pairingPort")
                runBlocking { Kadb.pair(host, pairingPort, code, "Pavo Game Booster") }
            }
            context.applicationContext.getSharedPreferences(PAIRING_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(PAIRING_CONFIRMED, true).commit()
            null
        } catch (error: Throwable) {
            if (generatedIdentity) synchronized(lock) { deleteIdentity(context) }
            Log.e(TAG, "Wireless ADB pairing failed at $host:$pairingPort", error)
            error.message ?: error.javaClass.simpleName
        }
    }

    /** Connect to the separate Wireless debugging session port and verify shell UID 2000. */
    @JvmStatic fun connect(context: Context, sessionPort: Int): String? {
        return connect(context, LOOPBACK, sessionPort)
    }

    /** Connect to the local endpoint discovered through Android NSD. */
    @JvmStatic fun connect(context: Context, host: String, sessionPort: Int): String? {
        if (!isSupported()) return "La conexión ADB integrada requiere Android 11 o superior."
        if (!isSafeHost(host) || sessionPort !in 1..65535) return "Puerto o dirección de conexión inválidos."
        return try {
            synchronized(lock) {
                restoreIdentity(context)
                if (!identityFilesExist(context)) throw IllegalStateException("Primero empareja Pavo desde Depuración inalámbrica.")
                Log.i(TAG, "Connecting to local Wireless ADB endpoint $host:$sessionPort")
                val candidate = Kadb.create(host, sessionPort, 5000, 12000)
                try {
                    val identity = candidate.shell("id -u")
                    if (identity.exitCode != 0 || identity.allOutput.trim() != "2000") {
                        candidate.close()
                        throw SecurityException("ADB no devolvió UID shell 2000; Pavo rechazó la conexión.")
                    }
                    connection?.close()
                    connection = candidate
                    context.applicationContext.getSharedPreferences(PAIRING_PREFS, Context.MODE_PRIVATE)
                        .edit().putBoolean(PAIRING_CONFIRMED, true).commit()
                } catch (error: Throwable) {
                    runCatching { candidate.close() }
                    throw error
                }
            }
            null
        } catch (error: Throwable) {
            Log.e(TAG, "Wireless ADB connection failed at $host:$sessionPort", error)
            error.message ?: error.javaClass.simpleName
        }
    }

    /** Strict allowlist shared with the former Shizuku UserService. */
    @JvmStatic fun execute(command: String, @Suppress("UNUSED_PARAMETER") timeoutMs: Long): String? {
        return synchronized(lock) {
            val current = connection ?: return@synchronized null
            if (!isAllowed(command)) return@synchronized null
            try {
                val response = current.shell(command)
                if (response.exitCode == 0) response.allOutput else {
                    Log.w(TAG, "Allowed shell command failed (exit=${response.exitCode}): ${response.allOutput.take(512)}")
                    null
                }
            } catch (error: Throwable) {
                // A single shell request can fail without the wireless transport
                // being dead (for example while the display stack is changing).
                // Probe the same socket before discarding the shared ADB session.
                Log.e(TAG, "ADB shell command failed; checking whether the shared session is still alive: $command", error)
                val sessionAlive = runCatching {
                    val probe = current.shell("id -u")
                    probe.exitCode == 0 && probe.allOutput.trim() == "2000"
                }.getOrDefault(false)
                if (sessionAlive) {
                    Log.w(TAG, "ADB session is still alive after command failure; keeping the shared connection.")
                } else {
                    Log.w(TAG, "ADB session probe failed; closing the unusable shared connection.")
                    if (connection === current) connection = null
                    runCatching { current.close() }
                }
                null
            }
        }
    }

    @JvmStatic fun disconnect() {
        synchronized(lock) {
            val current = connection
            connection = null
            runCatching { current?.close() }
        }
    }

    private fun isAllowed(command: String): Boolean {
        if (command.length > 512) return false
        if (command == "wm size; wm density" || command == "pm trim-caches 999G" || command in fpsCommands) return true
        if (latencyCommand.matches(command) || appMaintenanceCommand.matches(command)) return true
        val parts = command.split("&&")
        return parts.isNotEmpty() && parts.size <= 2 && parts.all { displayCommand.matches(it.trim()) }
    }

    private fun isSafeHost(host: String): Boolean = host.isNotBlank()
        && host.length <= 64 && host.matches(Regex("[0-9a-fA-F:.%_-]+"))

    private fun identityFilesExist(context: Context): Boolean {
        val directory = File(context.applicationContext.filesDir, IDENTITY_DIR)
        return File(directory, CERT_FILE).isFile && File(directory, KEY_FILE).isFile
    }

    private fun deleteIdentity(context: Context) {
        val directory = File(context.applicationContext.filesDir, IDENTITY_DIR)
        File(directory, CERT_FILE).delete()
        File(directory, KEY_FILE).delete()
        context.applicationContext.getSharedPreferences(PAIRING_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(PAIRING_CONFIRMED, false).commit()
    }

    private fun restoreIdentity(context: Context) {
        val directory = File(context.applicationContext.filesDir, IDENTITY_DIR)
        val cert = File(directory, CERT_FILE)
        val key = File(directory, KEY_FILE)
        if (cert.isFile && key.isFile) KadbCert.set(cert.readBytes(), key.readBytes())
    }

    private fun persistIdentity(context: Context) {
        val (certBytes, keyBytes) = KadbCert.getOrError()
        val directory = File(context.applicationContext.filesDir, IDENTITY_DIR)
        if (!directory.exists() && !directory.mkdirs()) throw IllegalStateException("No se pudo guardar la identidad ADB de Pavo.")
        writePrivateFile(File(directory, CERT_FILE), certBytes)
        writePrivateFile(File(directory, KEY_FILE), keyBytes)
    }

    private fun writePrivateFile(file: File, bytes: ByteArray) {
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.writeBytes(bytes)
        if (file.exists() && !file.delete()) throw IllegalStateException("No se pudo actualizar la identidad ADB.")
        if (!temporary.renameTo(file)) throw IllegalStateException("No se pudo guardar la identidad ADB.")
    }
}
