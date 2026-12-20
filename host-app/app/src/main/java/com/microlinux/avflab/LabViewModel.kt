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
import com.microlinux.avflab.core.StagedInfo
import com.microlinux.avflab.core.VmLogStatus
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
)

class LabViewModel(application: Application) : AndroidViewModel(application) {

    var uiState by mutableStateOf(LabUiState())
        private set

    private val consoleFile: File
        get() = File(getApplication<Application>().filesDir, "lab-console.log")

    init {
        val saved = runCatching { consoleFile.readLines().takeLast(200) }.getOrDefault(emptyList())
        uiState = uiState.copy(consoleLog = saved)
        note("App iniciada. Modo ADB asistido: la app no puede lanzar 'vm run-app' por SELinux/UID.")
        refresh()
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
