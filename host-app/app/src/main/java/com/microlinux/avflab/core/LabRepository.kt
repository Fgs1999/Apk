package com.microlinux.avflab.core

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CommandStep(
    val id: String,
    val title: String,
    val command: String,
    val note: String,
)

data class StagedFile(
    val name: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val sha256: String,
)

data class StagedInfo(
    val baseDir: String,
    val files: List<StagedFile>,
    val payloadPrepared: Boolean,
)

data class VmLogStatus(
    val vmLog: String = "",
    val consoleLog: String = "",
    val runOutput: String = "",
    val cid: String? = null,
    val payloadStarted: Boolean = false,
    val payloadReady: Boolean = false,
    val payloadFinished: Boolean = false,
    val payloadStopped: Boolean = false,
    val heartbeatCount: Int = 0,
    val payloadVersion: String? = null,
    val guestArch: String? = null,
    val guestMemory: String? = null,
    val encryptedStorage: Boolean? = null,
    val busyboxDetected: Boolean? = null,
    val probeLines: List<String> = emptyList(),
    val payloadLines: List<String> = emptyList(),
    val errorLines: List<String> = emptyList(),
)

/**
 * Local file staging, log reading and ADB command generation. Everything the
 * host app writes stays inside its own external files directory:
 *
 *   <external files>/payload/   extracted payload APK + config + checksums
 *   <external files>/scripts/   copy of the ADB helper scripts
 *   <external files>/logs/      vm.log / console.log copied back by ADB
 */
object LabRepository {

    const val PACKAGE_NAME = "com.microlinux.avflab"
    const val VM_DIR = "/data/local/tmp/microlinux-lab"
    const val VM_BIN = "/apex/com.android.virt/bin/vm"
    const val DEFAULT_MEM_MIB = 256
    const val APP_EXTERNAL_DIR = "/sdcard/Android/data/$PACKAGE_NAME/files"

    const val CLIENT_NAME = "microlab-client"

    private val ASSET_NAMES = listOf(
        "Microdroid-Payload.apk",
        "vm_config.json",
        CLIENT_NAME,
        "adb-preflight.sh",
        "adb-install.sh",
        "adb-prepare.sh",
        "adb-run.sh",
        "adb-stop.sh",
        "adb-logs.sh",
    )
    private val SCRIPT_NAMES = listOf(
        "adb-preflight.sh",
        "adb-install.sh",
        "adb-prepare.sh",
        "adb-run.sh",
        "adb-stop.sh",
        "adb-logs.sh",
    )

    fun baseDir(context: Context): File =
        (context.getExternalFilesDir(null) ?: context.filesDir).also { it.mkdirs() }

    fun payloadDir(context: Context): File = File(baseDir(context), "payload").also { it.mkdirs() }
    fun scriptsDir(context: Context): File = File(baseDir(context), "scripts").also { it.mkdirs() }
    fun logsDir(context: Context): File = File(baseDir(context), "logs").also { it.mkdirs() }

    /** Extracts the bundled payload APK, config and ADB scripts. Returns log lines. */
    fun prepareFiles(context: Context): List<String> {
        val lines = mutableListOf<String>()
        val pDir = payloadDir(context)
        val sDir = scriptsDir(context)
        val assets = runCatching { context.assets.list("")?.toSet() ?: emptySet() }.getOrDefault(emptySet())
        lines += "Directorio base: ${baseDir(context).absolutePath}"

        for (name in ASSET_NAMES) {
            if (name !in assets) {
                lines += "OMITIDO (no incluido en el APK host): $name"
                continue
            }
            val target = when {
                name.endsWith(".apk") || name == "vm_config.json" -> File(pDir, name)
                else -> File(sDir, name)
            }
            runCatching {
                context.assets.open(name).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                if (name.endsWith(".sh") || name == CLIENT_NAME) target.setExecutable(true, false)
                val digest = sha256(target)
                lines += "OK ${target.name} (${target.length()} bytes, sha256 ${digest.take(16)}…)"
            }.onFailure { error ->
                lines += "ERROR extrayendo $name: ${error.message}"
            }
        }

        val payload = File(pDir, "Microdroid-Payload.apk")
        val config = File(pDir, "vm_config.json")
        if (payload.isFile && config.isFile) {
            val sums = buildString {
                appendLine("# SHA-256 de los archivos preparados por la app host")
                appendLine("${sha256(payload)}  Microdroid-Payload.apk")
                appendLine("${sha256(config)}  vm_config.json")
                appendLine("# Generado: ${timestamp()}")
            }
            File(pDir, "SHA256SUMS.txt").writeText(sums)
            lines += "Payload y vm_config.json listos en ${pDir.absolutePath}"
        } else {
            lines += "ERROR: no se pudo preparar el APK de payload o vm_config.json"
        }
        lines += "Scripts ADB listos en ${sDir.absolutePath}"
        return lines
    }

    fun stagedInfo(context: Context): StagedInfo {
        val files = mutableListOf<StagedFile>()
        for (dir in listOf(payloadDir(context), scriptsDir(context))) {
            dir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                if (file.isFile) {
                    files += StagedFile(
                        name = file.name,
                        absolutePath = file.absolutePath,
                        sizeBytes = file.length(),
                        sha256 = runCatching { sha256(file) }.getOrDefault(""),
                    )
                }
            }
        }
        val payload = File(payloadDir(context), "Microdroid-Payload.apk")
        return StagedInfo(
            baseDir = baseDir(context).absolutePath,
            files = files,
            payloadPrepared = payload.isFile && payload.length() > 0,
        )
    }

    /** Reads VM logs copied back by the ADB scripts and extracts key states. */
    fun readLogs(context: Context): VmLogStatus {
        val dir = logsDir(context)
        val vmLog = readTail(File(dir, "vm.log"), 60_000)
        val consoleLog = readTail(File(dir, "console.log"), 40_000)
        val runOutput = readTail(File(dir, "run-output.log"), 40_000)
        val combined = buildString {
            append(runOutput)
            append('\n')
            append(vmLog)
        }
        val cidFile = runCatching { File(dir, "cid.txt").readText().trim() }.getOrDefault("")
        val cid = Regex("CID\\s+(\\d+)").find(combined)?.groupValues?.get(1)
            ?: Regex("(\\d+)").find(cidFile)?.groupValues?.get(1)

        val payloadLines = combined.lineSequence()
            .filter { it.contains("MICROLAB") || it.contains("[microlab]") }
            .map { it.trim() }
            .toList()
        val errorLines = combined.lineSequence()
            .filter {
                val lower = it.lowercase(Locale.ROOT)
                lower.contains("error") || lower.contains("failed") || lower.contains("denied")
            }
            .map { it.trim() }
            .toList()

        val version = payloadLines.firstOrNull { it.contains("Microdroid payload") }
            ?.substringAfter("Microdroid payload", "")?.trim()
            ?.takeIf { it.isNotEmpty() }
        val arch = payloadLines.firstOrNull { it.contains("architecture:") }
            ?.substringAfter("architecture:")?.trim()
        val memory = payloadLines.firstOrNull { it.contains("guest memory:") }
            ?.substringAfter("guest memory:")?.trim()
        val encryptedStorage = when {
            payloadLines.any { it.contains("encrypted storage path:") } -> true
            payloadLines.any { it.contains("encrypted storage: not configured") } -> false
            else -> null
        }
        val busyboxDetected = when {
            payloadLines.any { it.contains("BusyBox detectado") } -> true
            payloadLines.any { it.contains("No disponible: BusyBox") } -> false
            else -> null
        }
        val probeLines = combined.lineSequence()
            .filter { it.contains("[PROBE2]") }
            .map { line ->
                val idx = line.indexOf("[PROBE2]")
                line.substring(idx).trim()
            }
            .toList()

        return VmLogStatus(
            vmLog = vmLog,
            consoleLog = consoleLog,
            runOutput = runOutput,
            cid = cid,
            payloadStarted = combined.contains("payload started") || payloadLines.isNotEmpty(),
            payloadReady = combined.contains("payload is ready"),
            payloadFinished = combined.contains("payload finished"),
            payloadStopped = combined.contains("payload stopped cleanly"),
            heartbeatCount = Regex("heartbeat:").findAll(combined).count(),
            payloadVersion = version,
            guestArch = arch,
            guestMemory = memory,
            encryptedStorage = encryptedStorage,
            busyboxDetected = busyboxDetected,
            probeLines = probeLines.takeLast(160),
            payloadLines = payloadLines.takeLast(120),
            errorLines = errorLines.takeLast(60),
        )
    }

    /**
     * Commands for the ADB-assisted execution mode. Android 15 AOSP syntax
     * (android-15.0.0_r1, packages/modules/Virtualization/vm/src/main.rs):
     *   vm run-app [OPTIONS] <APK> <IDSIG> <INSTANCE_IMG>
     */
    fun commandSteps(memMib: Int = DEFAULT_MEM_MIB, storageMib: Int = 0): List<CommandStep> {
        val run = buildString {
            append("adb shell $VM_BIN run-app --name MicrodroidLinuxLab --mem $memMib")
            append(" --debug full")
            append(" --log $VM_DIR/logs/vm.log --console $VM_DIR/logs/console.log")
            if (storageMib > 0) {
                append(" --storage $VM_DIR/storage.img --storage-size ${storageMib * 1024 * 1024}")
            }
            append(" --config-path assets/vm_config.json")
            append(" $VM_DIR/Microdroid-Payload.apk $VM_DIR/payload.idsig $VM_DIR/instance.img")
        }
        return listOf(
            CommandStep(
                id = "info",
                title = "1 · Diagnóstico AVF (solo lectura)",
                command = "adb shell $VM_BIN info",
                note = "Muestra hypervisor, /dev/gzvm y si solo hay VMs no protegidas. No requiere root.",
            ),
            CommandStep(
                id = "push",
                title = "2 · Preparar directorio propio y copiar payload",
                command = "adb shell mkdir -p $VM_DIR/logs\n" +
                    "adb push Microdroid-Payload.apk $VM_DIR/Microdroid-Payload.apk",
                note = "Directorio independiente. No se usa ni se sobrescribe /data/local/tmp/microdroid/.",
            ),
            CommandStep(
                id = "idsig",
                title = "3 · Generar IDSIG con la CLI del dispositivo",
                command = "adb shell $VM_BIN create-idsig $VM_DIR/Microdroid-Payload.apk $VM_DIR/payload.idsig",
                note = "Sintaxis Android 15: vm create-idsig <apk> <idsig>. Crea/actualiza el IDSIG del APK firmado.",
            ),
            CommandStep(
                id = "run",
                title = "4 · Ejecutar con vm run-app",
                command = "[ -s $VM_DIR/instance_id ] || rm -f $VM_DIR/instance_id\n" + run,
                note = "Memoria inicial 256 MiB. instance.img (10 MiB) lo crea run-app si no existe. " +
                    "Si 'vm run-app --help' lista --instance-id-file, añádelo antes de las rutas " +
                    "(scripts/adb-run.sh lo detecta automáticamente). Un instance_id vacío (0 bytes) " +
                    "se borra antes de lanzar porque run-app lo lee con read_exact.",
            ),
            CommandStep(
                id = "status",
                title = "5 · Consultar estado y CID",
                command = "adb shell $VM_BIN list",
                note = "Lista las VMs en ejecución. El CID también aparece en la salida de run-app: 'with CID NNNN'.",
            ),
            CommandStep(
                id = "logs",
                title = "6 · Leer logs",
                command = "adb shell cat $VM_DIR/logs/vm.log\nadb shell cat $VM_DIR/logs/console.log",
                note = "vm.log contiene logcat del invitado (etiqueta MICROLAB); console.log la consola del kernel.",
            ),
            CommandStep(
                id = "stop",
                title = "7 · Detener la VM de forma segura",
                command = "adb shell pkill -TERM -f 'com.android.virt/bin/vm run-app'",
                note = "Android 15 no trae 'vm stop': se termina el proceso vm run-app en primer plano " +
                    "(o Ctrl+C en la terminal donde se ejecuta). El payload sale con código 0.",
            ),
        )
    }

    fun automaticRouteSteps(): List<CommandStep> = listOf(
        CommandStep(
            id = "auto-prepare",
            title = "Ruta automática · preparar",
            command = "bash scripts/adb-install.sh\nbash scripts/adb-prepare.sh",
            note = "Instala Microdroid-Linux-Lab.apk y genera el IDSIG en /data/local/tmp/microlinux-lab.",
        ),
        CommandStep(
            id = "auto-run",
            title = "Ruta automática · ejecutar",
            command = "bash scripts/adb-run.sh",
            note = "Detecta los flags reales con 'vm run-app --help', ejecuta la VM en primer plano y " +
                "copia los logs a la app. Opcional: LAB_MEM_MB=256 LAB_STORAGE_MB=0.",
        ),
        CommandStep(
            id = "auto-stop",
            title = "Ruta automática · detener",
            command = "bash scripts/adb-stop.sh",
            note = "Envía SIGTERM al proceso vm run-app desde otra terminal.",
        ),
    )

    fun runAppCommand(memMib: Int, storageMib: Int): String =
        commandSteps(memMib, storageMib).first { it.id == "run" }.command

    /**
     * Direct commands for aShell / Shizuku (UID 2000, no PC, no `adb shell`).
     * Files come from the app's external directory with `cp` instead of `adb push`,
     * the VM starts in the background with nohup and the vsock probe runs in
     * non-interactive mode (`microlab-client <CID> 5000 -c probe`).
     */
    fun aShellCommandSteps(memMib: Int, storageMib: Int): List<CommandStep> {
        val probeStorageMib = if (storageMib > 0) storageMib else 16
        val runBg = "nohup $VM_BIN run-app --name MicrodroidLinuxLab --mem $memMib --debug full " +
            "--log \$DIR/logs/vm.log --console \$DIR/logs/console.log " +
            "--storage \$DIR/storage.img --storage-size ${probeStorageMib * 1024 * 1024} " +
            "--config-path assets/vm_config.json --instance-id-file \$DIR/instance_id " +
            "\$DIR/Microdroid-Payload.apk \$DIR/payload.idsig \$DIR/instance.img " +
            "> \$DIR/logs/run.log 2>&1 < /dev/null &"
        return listOf(
            CommandStep(
                id = "ashell-prepare",
                title = "1 · Preparar desde la app (cp, sin adb push)",
                command = "DIR=$VM_DIR\n" +
                    "APP=$APP_EXTERNAL_DIR\n" +
                    "mkdir -p \$DIR/logs\n" +
                    "cp \$APP/payload/Microdroid-Payload.apk \$DIR/Microdroid-Payload.apk\n" +
                    "cp \$APP/scripts/$CLIENT_NAME \$DIR/$CLIENT_NAME\n" +
                    "chmod 755 \$DIR/$CLIENT_NAME\n" +
                    "[ -s \$DIR/instance_id ] || rm -f \$DIR/instance_id",
                note = "Pulsa antes 'Preparar archivos' en la app. Copia el payload y $CLIENT_NAME " +
                    "desde la carpeta de la app (ya no hace falta adb push). Borra un instance_id vacío.",
            ),
            CommandStep(
                id = "ashell-idsig",
                title = "2 · Generar IDSIG",
                command = "$VM_BIN create-idsig \$DIR/Microdroid-Payload.apk \$DIR/payload.idsig",
                note = "Usa la CLI del dispositivo (/apex/com.android.virt/bin/vm).",
            ),
            CommandStep(
                id = "ashell-run-bg",
                title = "3 · Lanzar vm run-app en segundo plano (nohup, storage $probeStorageMib MiB)",
                command = "[ -s \$DIR/instance_id ] || rm -f \$DIR/instance_id\n$runBg",
                note = "nohup + redirección a \$DIR/logs/run.log y stdin desde /dev/null: el prompt de " +
                    "aShell vuelve enseguida y puedes ejecutar la sonda en el mismo aShell. " +
                    "Si cambias el tamaño de storage, borra antes \$DIR/storage.img.",
            ),
            CommandStep(
                id = "ashell-probe",
                title = "4 · Leer CID y ejecutar la sonda por vsock (sin PTY)",
                command = "sleep 6\n" +
                    "CID=\$(grep -o 'with CID [0-9]*' \$DIR/logs/run.log | tail -1 | awk '{print \$3}')\n" +
                    "echo \"CID=\$CID\"\n" +
                    "\$DIR/$CLIENT_NAME \$CID 5000 -c probe",
                note = "Modo no interactivo: envía 'probe', hace shutdown(SHUT_WR) y muestra la respuesta " +
                    "de la sonda. Para otro comando: $CLIENT_NAME <CID> 5000 -c 'uname -a'.",
            ),
            CommandStep(
                id = "ashell-logs",
                title = "5 · Copiar logs a la app (sin adb pull)",
                command = "cp \$DIR/logs/run.log \$DIR/logs/vm.log \$DIR/logs/console.log \$APP/logs/ 2>/dev/null\n" +
                    "echo \"\$CID\" > \$APP/logs/cid.txt",
                note = "Luego abre la app y pulsa 'Actualizar logs' (VM o Diagnóstico).",
            ),
            CommandStep(
                id = "ashell-stop",
                title = "6 · Detener la VM",
                command = "pkill -TERM -f 'com.android.virt/bin/vm run-app'",
                note = "Envía SIGTERM al proceso vm run-app en segundo plano. El payload sale con código 0.",
            ),
        )
    }

    private fun readTail(file: File, limit: Int): String {
        if (!file.isFile) return ""
        return runCatching {
            val text = file.readText()
            if (text.length <= limit) text else text.takeLast(limit)
        }.getOrDefault("")
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
}
