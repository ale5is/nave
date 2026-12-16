package com.pavo.gamebooster

import android.content.Context
import android.os.Build
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * On-device ADB client for Android 11+ Wireless debugging.
 * Commands run directly through adbd as UID 2000; no Shizuku manager/server app is needed.
 */
object PavoAdbBridge {
    private const val LOOPBACK = "127.0.0.1"
    private const val IDENTITY_DIR = "adb-identity"
    private const val CERT_FILE = "adb-cert.pem"
    private const val KEY_FILE = "adb-private-key.pem"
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
        val directory = File(context.applicationContext.filesDir, IDENTITY_DIR)
        return File(directory, CERT_FILE).isFile && File(directory, KEY_FILE).isFile
    }

    /** Pair once using the six-digit code shown by Android Wireless debugging. */
    @JvmStatic fun pair(context: Context, pairingPort: Int, code: String): String? {
        if (!isSupported()) return "La conexión ADB integrada requiere Android 11 o superior."
        if (pairingPort !in 1..65535 || !code.matches(Regex("[0-9]{6}"))) {
            return "Puerto o código de emparejamiento inválido. El código debe tener seis dígitos."
        }
        return try {
            synchronized(lock) {
                restoreIdentity(context)
                if (!isPaired(context)) {
                    KadbCert.get(notAfter = System.currentTimeMillis() + IDENTITY_VALIDITY_MS)
                    persistIdentity(context)
                }
                runBlocking { Kadb.pair(LOOPBACK, pairingPort, code, "Pavo Game Booster") }
            }
            null
        } catch (error: Throwable) {
            error.message ?: error.javaClass.simpleName
        }
    }

    /** Connect to the separate Wireless debugging session port and verify shell UID 2000. */
    @JvmStatic fun connect(context: Context, sessionPort: Int): String? {
        if (!isSupported()) return "La conexión ADB integrada requiere Android 11 o superior."
        if (sessionPort !in 1..65535) return "Puerto de conexión inválido."
        return try {
            synchronized(lock) {
                restoreIdentity(context)
                if (!isPaired(context)) throw IllegalStateException("Primero empareja Pavo desde Depuración inalámbrica.")
                val candidate = Kadb.create(LOOPBACK, sessionPort, 5000, 12000)
                try {
                    val identity = candidate.shell("id -u")
                    if (identity.exitCode != 0 || identity.allOutput.trim() != "2000") {
                        candidate.close()
                        throw SecurityException("ADB no devolvió UID shell 2000; Pavo rechazó la conexión.")
                    }
                    connection?.close()
                    connection = candidate
                } catch (error: Throwable) {
                    runCatching { candidate.close() }
                    throw error
                }
            }
            null
        } catch (error: Throwable) {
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
                if (response.exitCode == 0) response.allOutput else null
            } catch (_: Throwable) {
                if (connection === current) connection = null
                runCatching { current.close() }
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
        if (command == "wm size; wm density" || command in fpsCommands) return true
        if (latencyCommand.matches(command) || appMaintenanceCommand.matches(command)) return true
        val parts = command.split("&&")
        return parts.isNotEmpty() && parts.size <= 2 && parts.all { displayCommand.matches(it.trim()) }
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
