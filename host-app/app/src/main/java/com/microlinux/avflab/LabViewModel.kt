package com.microlinux.avflab

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.microlinux.avflab.core.DeviceProbe
import com.microlinux.avflab.core.DeviceReport
import com.microlinux.avflab.core.LabRepository
import com.microlinux.avflab.core.ShizukuVmController
import com.microlinux.avflab.core.StagedInfo
import com.microlinux.avflab.core.VmLogStatus
import rikka.shizuku.Shizuku
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class LabUiState(
    val report: DeviceReport? = null,
    val staged: StagedInfo? = null,
    val logs: VmLogStatus = VmLogStatus(),
    val consoleLog: List<String> = emptyList(),
    val busy: Boolean = false,
    val memMib: Int = LabRepository.DEFAULT_MEM_MIB,
    val storageMib: Int = 0,
    val lastPreparedAt: String? = null,
    val shizukuStatus: String = "No comprobado",
    val shizukuReady: Boolean = false,
    val shizukuBindError: String = "",
    val probeResult: String = "",
    val preflightResult: String = "",
    val autoSondaRunning: Boolean = false,
    val autoSondaStatus: String = "",
    val autoSondaReport: String = "",
    val stopVmAfterProbe: Boolean = false,
)

class LabViewModel(application: Application) : AndroidViewModel(application) {

    var uiState by mutableStateOf(LabUiState())
        private set

    private val shizuku = ShizukuVmController(application)

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        val granted = grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED
        uiState = uiState.copy(
            shizukuReady = granted && shizuku.ping(),
            shizukuStatus = if (granted) "Shizuku autorizado" else "Shizuku denegado",
        )
        note(if (granted) "Shizuku autorizado correctamente." else "Permiso Shizuku denegado.")
    }

    private val consoleFile: File
        get() = File(getApplication<Application>().filesDir, "lab-console.log")

    init {
        val saved = runCatching { consoleFile.readLines().takeLast(200) }.getOrDefault(emptyList())
        uiState = uiState.copy(consoleLog = saved)
        shizuku.addPermissionListener(shizukuPermissionListener)
        refreshShizukuStatus()
        note("App iniciada. Usa Shizuku para ejecutar la VM desde la propia app.")
        viewModelScope.launch {
            if (shizuku.ping() && shizuku.hasPermission()) {
                val ok = withContext(Dispatchers.IO) { shizuku.bind() }
                if (ok) {
                    val list = withContext(Dispatchers.IO) { shizuku.listVm() }
                    val copy = withContext(Dispatchers.IO) { shizuku.copyLogs() }
                    note("Auto-vinculado a Shizuku. ${list.take(120)}")
                    val app = getApplication<Application>()
                    val logs = withContext(Dispatchers.IO) { LabRepository.readLogs(app) }
                    uiState = uiState.copy(logs = logs, shizukuReady = true, shizukuStatus = "Servicio Shizuku vinculado")
                } else {
                    uiState = uiState.copy(shizukuBindError = shizuku.lastBindError)
                }
            }
        }
        refresh()
    }

    override fun onCleared() {
        super.onCleared()
        shizuku.removePermissionListener(shizukuPermissionListener)
        shizuku.unbind()
    }

    fun refresh() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            uiState = uiState.copy(busy = true)
            val (report, staged, logs) = withContext(Dispatchers.IO) {
                Triple(
                    DeviceProbe.collect(app),
                    LabRepository.stagedInfo(app),
                    LabRepository.readLogs(app),
                )
            }
            uiState = uiState.copy(
                report = report,
                staged = staged,
                logs = logs,
                busy = false,
                lastPreparedAt = uiState.lastPreparedAt,
            )
            note(
                "Diagnóstico: AVF=${if (report.avfFeature) "sí" else "no"}, " +
                    "/dev/gzvm=${if (report.gzvmPresent) "sí" else "no"}, " +
                    "CID=${logs.cid ?: "sin VM detectada"}, payload listo=${logs.payloadReady}"
            )
        }
    }

    fun prepareFiles() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            uiState = uiState.copy(busy = true)
            val lines = withContext(Dispatchers.IO) {
                val result = LabRepository.prepareFiles(app)
                result
            }
            lines.forEach { note(it) }
            val (staged, logs) = withContext(Dispatchers.IO) {
                LabRepository.stagedInfo(app) to LabRepository.readLogs(app)
            }
            uiState = uiState.copy(
                staged = staged,
                logs = logs,
                busy = false,
                lastPreparedAt = LabRepository.timestamp(),
            )
            note("Archivos preparados en ${staged.baseDir}. Ya se pueden copiar con ADB a ${LabRepository.VM_DIR}.")
        }
    }

    fun setMemMib(value: Int) {
        val clamped = value.coerceIn(128, 2048)
        uiState = uiState.copy(memMib = clamped)
        note("Memoria de la VM ajustada a $clamped MiB (controlada; mínimo 128, máximo 2048).")
    }

    fun setStorageMib(value: Int) {
        val clamped = value.coerceIn(0, 256)
        uiState = uiState.copy(storageMib = clamped)
        note(
            if (clamped == 0) "Almacenamiento cifrado desactivado."
            else "Almacenamiento cifrado activado: $clamped MiB (--storage, fase 5 experimental)."
        )
    }

    fun refreshShizukuStatus() {
        val ready = shizuku.hasPermission() && shizuku.ping()
        val status = when {
            !shizuku.ping() -> "Shizuku no disponible (inicia Shizuku)"
            shizuku.isPreV11() -> "Shizuku demasiado antiguo"
            !shizuku.hasPermission() -> "Shizuku no autorizado"
            else -> "Shizuku listo (v${shizuku.version()})"
        }
        uiState = uiState.copy(shizukuStatus = status, shizukuReady = ready, shizukuBindError = if (ready) uiState.shizukuBindError else uiState.shizukuBindError)
    }

    fun setStopVmAfterProbe(value: Boolean) {
        uiState = uiState.copy(stopVmAfterProbe = value)
    }

    fun authorizeShizuku() {
        if (!shizuku.ping()) {
            note("Shizuku no está en ejecución. Ábrelo y vuelve a intentar.")
            return
        }
        if (shizuku.hasPermission()) {
            note("Shizuku ya estaba autorizado.")
            refreshShizukuStatus()
            return
        }
        shizuku.requestPermission(1001)
        note("Solicitud de permiso Shizuku enviada. Acepta en el diálogo de Shizuku.")
    }

    fun bindShizuku() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            uiState = uiState.copy(busy = true)
            val ok = withContext(Dispatchers.IO) { shizuku.bind() }
            uiState = uiState.copy(
                busy = false,
                shizukuReady = ok,
                shizukuStatus = if (ok) "Servicio Shizuku vinculado" else "No se pudo vincular el servicio",
                shizukuBindError = if (ok) "" else shizuku.lastBindError,
            )
            note(if (ok) "Servicio Shizuku vinculado (UID 2000)." else "Error al vincular: ${shizuku.lastBindError}")
        }
    }

    fun startVmShizuku(withStorage: Boolean) {
        val storage = if (withStorage) (if (uiState.storageMib > 0) uiState.storageMib else 16) else 0
        val app = getApplication<Application>()
        viewModelScope.launch {
            uiState = uiState.copy(busy = true)
            note("Preparando archivos en el teléfono (Shizuku)…")
            val prep = withContext(Dispatchers.IO) { shizuku.prepareFiles() }
            note(prep)
            note("Generando IDSIG (Shizuku)…")
            val idsig = withContext(Dispatchers.IO) { shizuku.createIdsig() }
            note(idsig)
            note("Iniciando VM (Shizuku)…")
            val run = withContext(Dispatchers.IO) { shizuku.startVm(uiState.memMib, storage) }
            note(run)
            if (withStorage) note("Storage cifrado: $storage MiB")
            kotlinx.coroutines.delay(3000)
            val (staged, logs) = withContext(Dispatchers.IO) {
                LabRepository.stagedInfo(app) to LabRepository.readLogs(app)
            }
            uiState = uiState.copy(
                staged = staged,
                logs = logs,
                busy = false,
                lastPreparedAt = LabRepository.timestamp(),
            )
            note("VM lanzada. CID=${logs.cid ?: "pendiente"}. Pulsa 'Ejecutar sonda'.")
        }
    }

    fun runProbeShizuku(command: String = "probe") {
        val app = getApplication<Application>()
        viewModelScope.launch {
            uiState = uiState.copy(busy = true)
            note("Ejecutando '$command' por vsock (Shizuku)…")
            val result = withContext(Dispatchers.IO) { shizuku.runProbe(command) }
            uiState = uiState.copy(probeResult = result, busy = false)
            note("Sonda: ${result.take(200)}")
            val logs = withContext(Dispatchers.IO) { LabRepository.readLogs(app) }
            uiState = uiState.copy(logs = logs)
        }
    }

    fun runAutoSonda() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            uiState = uiState.copy(busy = true, autoSondaRunning = true, autoSondaReport = "", autoSondaStatus = "1/8 Autorizando Shizuku…")
            if (!shizuku.ping()) {
                uiState = uiState.copy(busy = false, autoSondaRunning = false, autoSondaStatus = "ERROR: Shizuku no disponible. Inicia Shizuku.")
                return@launch
            }
            if (!shizuku.hasPermission()) {
                uiState = uiState.copy(busy = false, autoSondaRunning = false, autoSondaStatus = "ERROR: Shizuku no autorizado. Pulsa 'Autorizar Shizuku'.")
                return@launch
            }
            uiState = uiState.copy(autoSondaStatus = "2/8 Vinculando UserService…")
            val bound = withContext(Dispatchers.IO) { shizuku.bind() }
            if (!bound) {
                val err = shizuku.lastBindError
                uiState = uiState.copy(busy = false, autoSondaRunning = false, autoSondaStatus = "ERROR al vincular: $err", shizukuBindError = err)
                return@launch
            }
            uiState = uiState.copy(shizukuReady = true, shizukuStatus = "Servicio Shizuku vinculado", shizukuBindError = "")

            uiState = uiState.copy(autoSondaStatus = "3/8 Preflight AVF…")
            val preflight = withContext(Dispatchers.IO) { shizuku.preflight() }
            uiState = uiState.copy(preflightResult = preflight)
            note("Preflight:\n$preflight")

            uiState = uiState.copy(autoSondaStatus = "4/8 Preparando archivos…")
            val prep = withContext(Dispatchers.IO) { shizuku.prepareFiles() }
            note(prep)
            val idsig = withContext(Dispatchers.IO) { shizuku.createIdsig() }
            note(idsig)

            val storage = if (uiState.storageMib > 0) uiState.storageMib else 16
            uiState = uiState.copy(autoSondaStatus = "5/8 Iniciando VM (${uiState.memMib} MiB, storage $storage MiB)…")
            val run = withContext(Dispatchers.IO) { shizuku.startVm(uiState.memMib, storage) }
            note(run)

            uiState = uiState.copy(autoSondaStatus = "6/8 Esperando CID y sonda vsock (hasta 15 s)…")
            var cid: String? = null
            var probeResult = ""
            var success = false
            for (i in 1..38) {
                kotlinx.coroutines.delay(400)
                if (!shizuku.vmAlive()) {
                    note("VM no sigue viva en el intento $i.")
                    break
                }
                val list = withContext(Dispatchers.IO) { shizuku.listVm() }
                val m = Regex("CID\\s+(\\d+)").find(list) ?: Regex("(\\d{4,})").find(list)
                if (m != null) {
                    cid = m.groupValues[1]
                    val attempt = withContext(Dispatchers.IO) { shizuku.runProbe("probe") }
                    if (!attempt.startsWith("ERROR")) {
                        probeResult = attempt
                        success = true
                        break
                    } else {
                        probeResult = attempt
                    }
                }
            }
            if (cid == null) {
                val list = withContext(Dispatchers.IO) { shizuku.listVm() }
                note("No se obtuvo CID. listVm: ${list.take(200)}")
            }

            uiState = uiState.copy(autoSondaStatus = "7/8 Copiando logs…")
            val copyRes = withContext(Dispatchers.IO) { shizuku.copyLogs() }
            note(copyRes)
            val logs = withContext(Dispatchers.IO) { LabRepository.readLogs(app) }
            uiState = uiState.copy(logs = logs, probeResult = if (probeResult.isNotBlank()) probeResult else uiState.probeResult)

            if (uiState.stopVmAfterProbe) {
                uiState = uiState.copy(autoSondaStatus = "8/8 Deteniendo VM…")
                val stop = withContext(Dispatchers.IO) { shizuku.stopVm() }
                note(stop)
            } else {
                uiState = uiState.copy(autoSondaStatus = "8/8 Listo (VM en ejecución)")
            }

            val report = buildString {
                appendLine("=== AUTO-SONDA (1 clic) ===")
                appendLine("Estado: ${if (success) "OK" else "FALLO/PARCIAL"}")
                appendLine("CID: ${cid ?: logs.cid ?: "—"}")
                appendLine()
                appendLine("--- PREFLIGHT ---")
                appendLine(preflight)
                appendLine()
                appendLine("--- PROBE ---")
                appendLine(if (probeResult.isNotBlank()) probeResult else uiState.probeResult)
                appendLine()
                appendLine("--- run.log (últimas 40 líneas) ---")
                appendLine(logs.runOutput.lines().takeLast(40).joinToString("\n"))
                appendLine()
                appendLine("--- vm.log (últimas 40 líneas) ---")
                appendLine(logs.vmLog.lines().takeLast(40).joinToString("\n"))
            }
            uiState = uiState.copy(
                autoSondaReport = report,
                autoSondaStatus = if (success) "Completado OK (CID=${cid ?: logs.cid})" else "Completado con incidencias",
                busy = false,
                autoSondaRunning = false,
            )
            note(if (success) "Auto-sonda completada OK." else "Auto-sonda completada con incidencias.")
        }
    }

    fun refreshLogsShizuku() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            uiState = uiState.copy(busy = true)
            val copyRes = withContext(Dispatchers.IO) { shizuku.copyLogs() }
            note(copyRes)
            val logs = withContext(Dispatchers.IO) { LabRepository.readLogs(app) }
            uiState = uiState.copy(logs = logs, busy = false)
            note("Logs actualizados. CID=${logs.cid ?: "—"}")
        }
    }

    fun stopVmShizuku() {
        viewModelScope.launch {
            uiState = uiState.copy(busy = true)
            val res = withContext(Dispatchers.IO) { shizuku.stopVm() }
            note(res)
            uiState = uiState.copy(busy = false)
        }
    }

    fun note(message: String) {
        val line = "[${LabRepository.timestamp()}] $message"
        val updated = (uiState.consoleLog + line).takeLast(200)
        uiState = uiState.copy(consoleLog = updated)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                consoleFile.parentFile?.mkdirs()
                consoleFile.writeText(updated.joinToString("\n"))
            }
        }
    }

    fun clearConsole() {
        uiState = uiState.copy(consoleLog = emptyList())
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { consoleFile.writeText("") }
        }
    }
}
