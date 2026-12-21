package com.microlinux.avflab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.microlinux.avflab.LabUiState
import com.microlinux.avflab.core.CheckState
import com.microlinux.avflab.core.CommandStep
import com.microlinux.avflab.core.DeviceReport
import com.microlinux.avflab.core.LabRepository
import com.microlinux.avflab.core.StatusRow
import com.microlinux.avflab.core.VmLogStatus

private const val LAB_CLIENT = LabRepository.CLIENT_NAME

private fun stateColor(state: CheckState): Color = when (state) {
    CheckState.OK -> LabColors.Green
    CheckState.WARN -> LabColors.Amber
    CheckState.ERROR -> LabColors.Red
    CheckState.INFO -> LabColors.Cyan
}

@Composable
private fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun LabCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = LabColors.Surface,
        border = BorderStroke(1.dp, LabColors.Outline),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = LabColors.Cyan,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.weight(1f),
                )
                trailing?.invoke()
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
fun StatePill(text: String, state: CheckState) {
    val color = stateColor(state)
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = text,
                color = color,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun StatusRowView(row: StatusRow) {
    val color = stateColor(row.state)
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Box(
            Modifier
                .padding(top = 5.dp)
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(row.label, fontSize = 11.sp, color = LabColors.Muted)
            Text(
                text = row.value,
                fontSize = 12.sp,
                color = LabColors.Text,
                fontFamily = FontFamily.Monospace,
            )
            row.detail?.let {
                Text(it, fontSize = 10.sp, color = LabColors.Muted, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
fun MonoBlock(text: String, modifier: Modifier = Modifier, maxHeight: Dp = 210.dp) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = LabColors.SurfaceAlt,
        border = BorderStroke(1.dp, LabColors.Outline),
    ) {
        Box(
            Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(9.dp)
        ) {
            Text(
                text = text.ifEmpty { "(vacío)" },
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = LabColors.Text,
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, color: Color = LabColors.Text) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, fontSize = 11.sp, color = LabColors.Muted)
        Text(value, fontSize = 12.sp, color = color, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun CommandStepCard(step: CommandStep, onCopy: (String, String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Text(step.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LabColors.Text)
        Spacer(Modifier.height(3.dp))
        Text(step.note, fontSize = 11.sp, color = LabColors.Muted, lineHeight = 15.sp)
        Spacer(Modifier.height(5.dp))
        MonoBlock(text = step.command, maxHeight = 96.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onCopy(step.title, step.command) }) {
                Text("Copiar comando", color = LabColors.Cyan, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) LabColors.Cyan.copy(alpha = 0.16f) else LabColors.SurfaceAlt,
        border = BorderStroke(1.dp, if (selected) LabColors.Cyan else LabColors.Outline),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            color = if (selected) LabColors.Cyan else LabColors.Muted,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

private fun vmSummary(logs: VmLogStatus): Pair<String, CheckState> = when {
    logs.payloadReady -> "Payload listo en la VM${logs.cid?.let { " · CID $it" } ?: ""}" to CheckState.OK
    logs.payloadStarted -> "Payload iniciado${logs.cid?.let { " · CID $it" } ?: ""}" to CheckState.WARN
    logs.cid != null -> "VM iniciada · CID ${logs.cid} (sin señal de payload)" to CheckState.WARN
    logs.vmLog.isNotEmpty() || logs.runOutput.isNotEmpty() -> "Logs presentes, sin VM activa detectada" to CheckState.INFO
    else -> "Sin ejecución registrada" to CheckState.INFO
}

// ---------------------------------------------------------------------------
// 1. Dashboard
// ---------------------------------------------------------------------------

@Composable
fun DashboardScreen(state: LabUiState, onRefresh: () -> Unit) {
    val report = state.report
    ScreenColumn {
        if (report == null) {
            LabCard("RESUMEN AVF") {
                Text("Analizando dispositivo…", color = LabColors.Muted, fontSize = 12.sp)
            }
            return@ScreenColumn
        }

        LabCard("RESUMEN AVF") {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatePill(
                    if (report.avfFeature) "AVF presente" else "AVF ausente",
                    if (report.avfFeature) CheckState.OK else CheckState.ERROR,
                )
                StatePill(
                    when (report.hypervisorFlag) {
                        "1" -> "Hypervisor: habilitado (1)"
                        "" -> "Hypervisor: prop no legible"
                        else -> "Hypervisor: ${report.hypervisorFlag}"
                    },
                    when (report.hypervisorFlag) {
                        "1" -> CheckState.OK
                        "" -> CheckState.WARN
                        else -> CheckState.ERROR
                    },
                )
                StatePill(
                    if (report.gzvmPresent) "/dev/gzvm presente" else "/dev/gzvm ausente",
                    if (report.gzvmPresent) CheckState.OK else CheckState.WARN,
                )
                val (vmText, vmState) = vmSummary(state.logs)
                StatePill(vmText, vmState)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${report.deviceLabel} · ${report.androidLabel}",
                fontSize = 12.sp,
                color = LabColors.Text,
            )
            Text(
                "ABI: ${report.arch} · UID app: ${report.appUid} · root: ${if (report.isRoot) "sí" else "no"}",
                fontSize = 11.sp,
                color = LabColors.Muted,
                fontFamily = FontFamily.Monospace,
            )
        }

        LabCard("INDICADORES DEL DISPOSITIVO") {
            val wanted = listOf(
                "Característica AVF",
                "Hypervisor (prop)",
                "Hypervisor (versión)",
                "/dev/gzvm (GenieZone)",
                "/dev/kvm",
                "Arquitectura",
                "Microdroid",
                "APEX com.android.virt",
                "Binario vm",
                "RAM",
                "Almacenamiento /data",
            )
            val rows = report.rows.filter { it.label in wanted }
            rows.forEachIndexed { index, row ->
                StatusRowView(row)
                if (index != rows.lastIndex) {
                    HorizontalDivider(color = LabColors.Outline)
                }
            }
        }

        LabCard("ESTADO DE LA VM (SEGÚN LOGS)") {
            val logs = state.logs
            val (text, st) = vmSummary(logs)
            StatePill(text, st)
            Spacer(Modifier.height(6.dp))
            InfoLine("CID", logs.cid ?: "—")
            InfoLine("Payload iniciado / listo / detenido", "${logs.payloadStarted} / ${logs.payloadReady} / ${logs.payloadStopped}")
            InfoLine("Latidos (heartbeat) registrados", logs.heartbeatCount.toString())
            InfoLine("Versión del payload", logs.payloadVersion ?: "—")
            InfoLine("Arquitectura del invitado", logs.guestArch ?: "—")
            InfoLine("Memoria del invitado", logs.guestMemory ?: "—")
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = onRefresh) {
                Text("Actualizar diagnóstico y logs")
            }
        }

        LabCard("MODO DE EJECUCIÓN") {
            Text(
                "La app host NO inicia la VM por sí misma: MANAGE_VIRTUAL_MACHINE es un permiso de " +
                    "sistema restringido y el binario /apex/com.android.virt/bin/vm no es ejecutable " +
                    "desde el UID de una app normal.",
                fontSize = 12.sp,
                color = LabColors.Text,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Modo ADB asistido: la app diagnostica el dispositivo, prepara el payload y genera " +
                    "comandos verificables. Tú los ejecutas por ADB. No se pide root ni se modifican " +
                    "particiones, SELinux ni el APEX del sistema.",
                fontSize = 12.sp,
                color = LabColors.Muted,
                lineHeight = 17.sp,
            )
        }

        Spacer(Modifier.height(18.dp))
    }
}

// ---------------------------------------------------------------------------
// 2. VM Manager
// ---------------------------------------------------------------------------

@Composable
fun VmManagerScreen(
    state: LabUiState,
    onPrepare: () -> Unit,
    onRefresh: () -> Unit,
    onCopy: (String, String) -> Unit,
    onMemChange: (Int) -> Unit,
    onStorageChange: (Int) -> Unit,
    onAuthorizeShizuku: () -> Unit = {},
    onBindShizuku: () -> Unit = {},
    onStartVmShizuku: (Boolean) -> Unit = {},
    onRunProbeShizuku: (String) -> Unit = {},
    onRefreshLogsShizuku: () -> Unit = {},
    onStopVmShizuku: () -> Unit = {},
    onRefreshShizukuStatus: () -> Unit = {},
    onRunAutoSonda: () -> Unit = {},
    onSetStopVmAfterProbe: (Boolean) -> Unit = {},
) {
    val logs = state.logs
    val staged = state.staged
    ScreenColumn {
        LabCard("ESTADO DE LA VM") {
            val (text, st) = vmSummary(logs)
            StatePill(text, st)
            Spacer(Modifier.height(6.dp))
            InfoLine("CID", logs.cid ?: "— (aparece en la salida de vm run-app o en 'vm list')")
            InfoLine("Directorio de trabajo de la VM", LabRepository.VM_DIR)
            InfoLine(
                "Payload",
                "iniciado=${logs.payloadStarted} · listo=${logs.payloadReady} · terminado=${logs.payloadFinished} · detenido limpio=${logs.payloadStopped}",
            )
            InfoLine("Latidos", logs.heartbeatCount.toString())
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPrepare, enabled = !state.busy) {
                    Text(if (state.busy) "Trabajando…" else "Preparar archivos")
                }
                OutlinedButton(onClick = onRefresh) {
                    Text("Actualizar logs")
                }
            }
        }

        var showManual by remember { mutableStateOf(false) }

        LabCard("SHIZUKU · CONTROL DIRECTO (SIN PC)") {
            Text(
                "Estado: ${state.shizukuStatus}",
                fontSize = 12.sp,
                color = if (state.shizukuReady) LabColors.Green else LabColors.Amber,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "CID: ${state.logs.cid ?: "—"} · ${if (state.logs.payloadReady || state.logs.cid != null) "RUNNING" else "STOPPED"}",
                fontSize = 12.sp,
                color = LabColors.Text,
                fontFamily = FontFamily.Monospace,
            )
            if (state.shizukuBindError.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Error técnico: ${state.shizukuBindError}",
                    fontSize = 11.sp,
                    color = LabColors.Red,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAuthorizeShizuku, enabled = !state.busy) {
                    Text("Autorizar Shizuku")
                }
                OutlinedButton(onClick = onBindShizuku, enabled = !state.busy && state.shizukuReady) {
                    Text("Vincular servicio")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRunAutoSonda, enabled = !state.busy && state.shizukuReady) {
                    Text(if (state.autoSondaRunning) "Auto-sonda en curso…" else "Auto-Sonda (1 clic)")
                }
                OutlinedButton(onClick = { onSetStopVmAfterProbe(!state.stopVmAfterProbe) }, enabled = !state.busy) {
                    Text(if (state.stopVmAfterProbe) "Detener VM al terminar: SÍ" else "Detener VM al terminar: NO")
                }
            }
            if (state.autoSondaStatus.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    state.autoSondaStatus,
                    fontSize = 11.sp,
                    color = LabColors.Cyan,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onStartVmShizuku(false) }, enabled = !state.busy && state.shizukuReady) {
                    Text("Iniciar VM (sin storage)")
                }
                Button(onClick = { onStartVmShizuku(true) }, enabled = !state.busy && state.shizukuReady) {
                    Text("Iniciar VM (con storage)")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onRunProbeShizuku("probe") }, enabled = !state.busy && state.shizukuReady) {
                    Text("Ejecutar sonda (probe)")
                }
                OutlinedButton(onClick = onRefreshLogsShizuku, enabled = !state.busy && state.shizukuReady) {
                    Text("Actualizar logs")
                }
                OutlinedButton(onClick = onStopVmShizuku, enabled = !state.busy && state.shizukuReady) {
                    Text("Detener VM")
                }
            }
            if (state.probeResult.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text("Resultado de la sonda:", fontSize = 11.sp, color = LabColors.Muted)
                MonoBlock(text = state.probeResult, maxHeight = 160.dp)
            }
            if (state.autoSondaReport.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text("Reporte completo auto-sonda:", fontSize = 11.sp, color = LabColors.Muted)
                MonoBlock(text = state.autoSondaReport, maxHeight = 220.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onCopy("auto-sonda", state.autoSondaReport) }) {
                        Text("Copiar reporte completo", color = LabColors.Cyan, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onRefreshShizukuStatus) {
                Text("Actualizar estado Shizuku", color = LabColors.Cyan, fontSize = 12.sp)
            }
        }

        LabCard("MODO MANUAL AVANZADO (ADB / aShell)") {
            Text(
                "Comandos ADB/aShell ocultos por defecto. Pulsa para mostrar.",
                fontSize = 11.sp,
                color = LabColors.Muted,
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { showManual = !showManual }) {
                Text(if (showManual) "Ocultar comandos manuales" else "Mostrar comandos manuales")
            }
            if (showManual) {
                Spacer(Modifier.height(8.dp))
            }
        }

        LabCard("ARCHIVOS PREPARADOS POR LA APP") {
            if (staged == null || staged.files.isEmpty()) {
                Text(
                    "Aún no hay archivos preparados. Pulsa 'Preparar archivos' para extraer " +
                        "Microdroid-Payload.apk, vm_config.json y los scripts ADB del APK host.",
                    fontSize = 12.sp,
                    color = LabColors.Muted,
                    lineHeight = 17.sp,
                )
            } else {
                InfoLine("Directorio de la app", staged.baseDir)
                InfoLine(
                    "Payload listo para copiar",
                    if (staged.payloadPrepared) "Sí (Microdroid-Payload.apk)" else "No",
                    if (staged.payloadPrepared) LabColors.Green else LabColors.Red,
                )
                if (state.lastPreparedAt != null) {
                    InfoLine("Última preparación", state.lastPreparedAt)
                }
                Spacer(Modifier.height(4.dp))
                staged.files.forEach { file ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            text = file.name,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = LabColors.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${file.sizeBytes} B",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = LabColors.Muted,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "ADB debe copiar estos archivos desde la app al directorio propio de la VM: " +
                        "${LabRepository.VM_DIR} (nunca /data/local/tmp/microdroid/).",
                    fontSize = 11.sp,
                    color = LabColors.Muted,
                    lineHeight = 15.sp,
                )
            }
        }

        LabCard("MEMORIA Y ALMACENAMIENTO DE LA VM") {
            InfoLine("Memoria inicial (--mem)", "${state.memMib} MiB")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(128, 256, 512, 1024).forEach { value ->
                    SelectChip("$value MiB", state.memMib == value) { onMemChange(value) }
                }
            }
            Spacer(Modifier.height(8.dp))
            InfoLine("Almacenamiento cifrado (--storage)", if (state.storageMib == 0) "Desactivado" else "${state.storageMib} MiB")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(0, 16, 64, 256).forEach { value ->
                    SelectChip(if (value == 0) "Sin storage" else "$value MiB", state.storageMib == value) {
                        onStorageChange(value)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "La memoria se limita a 128–2048 MiB (valor inicial recomendado: 256 MiB para 4 GB " +
                    "de RAM física). El almacenamiento cifrado es opcional; la sonda de fase 2 lo " +
                    "prueba con 16 MiB (--storage) y verifica su persistencia entre arranques.",
                fontSize = 11.sp,
                color = LabColors.Muted,
                lineHeight = 15.sp,
            )
        }

        if (showManual) {
        LabCard("COMANDOS ADB · EJECUCIÓN ASISTIDA") {
            Text(
                "Estos comandos se ejecutan en tu ordenador con ADB (UID 2000, sin root). " +
                    "Usan la sintaxis real de 'vm run-app' en Android 15: [OPCIONES] APK IDSIG INSTANCE.",
                fontSize = 11.sp,
                color = LabColors.Muted,
                lineHeight = 15.sp,
            )
            Spacer(Modifier.height(8.dp))
            LabRepository.commandSteps(state.memMib, state.storageMib).forEach { step ->
                CommandStepCard(step, onCopy)
            }
            Text(
                "Instance ID: si 'vm run-app --help' del dispositivo incluye --instance-id-file, " +
                    "añade '--instance-id-file /data/local/tmp/microlinux-lab/instance_id' antes de las " +
                    "rutas. scripts/adb-run.sh comprueba la ayuda real y lo añade solo. instance.img lo " +
                    "crea run-app automáticamente si no existe.",
                fontSize = 11.sp,
                color = LabColors.Amber,
                lineHeight = 15.sp,
            )
        }

        LabCard("COMANDOS DIRECTOS · aShell / Shizuku (SIN PC)") {
            Text(
                "Sin PC y sin 'adb shell'. Pulsa antes 'Preparar archivos' en la app: el payload, " +
                    "vm_config.json, los scripts y $LAB_CLIENT quedan en " +
                    "${LabRepository.APP_EXTERNAL_DIR}. Aquí se copian con 'cp' a " +
                    "${LabRepository.VM_DIR}, la VM se lanza en segundo plano con nohup y la sonda " +
                    "se ejecuta desde el mismo aShell sin TTY (-c 'probe').",
                fontSize = 11.sp,
                color = LabColors.Muted,
                lineHeight = 15.sp,
            )
            Spacer(Modifier.height(8.dp))
            LabRepository.aShellCommandSteps(state.memMib, state.storageMib).forEach { step ->
                CommandStepCard(step, onCopy)
            }
            Text(
                "La sonda usa --storage con ${if (state.storageMib > 0) "${state.storageMib} MiB" else "16 MiB (valor por defecto)"}. " +
                    "Modo interactivo completo (raw TTY): $LAB_CLIENT <CID> 5000 desde 'adb shell -t' " +
                    "o Termux+ADB; en aShell usa siempre -c '<comando>' o una tubería.",
                fontSize = 11.sp,
                color = LabColors.Amber,
                lineHeight = 15.sp,
            )
        }

        LabCard("RUTA AUTOMÁTICA (SCRIPTS INCLUIDOS)") {
            LabRepository.automaticRouteSteps().forEach { step ->
                CommandStepCard(step, onCopy)
            }
        }
        }

        Spacer(Modifier.height(18.dp))
    }
}

// ---------------------------------------------------------------------------
// 3. Linux Environment
// ---------------------------------------------------------------------------

@Composable
fun LinuxScreen(state: LabUiState) {
    val logs = state.logs
    val report = state.report
    ScreenColumn {
        LabCard("PAYLOAD MICRODROID") {
            InfoLine("Producto", "Microdroid Linux Lab · fase 2 (sonda previa a BusyBox/shell)")
            InfoLine("Versión del payload", logs.payloadVersion ?: "0.2.0-stage2-probe (incluida en el APK)")
            InfoLine("ABI de compilación", "arm64-v8a (ELF64 AArch64, solo ARM64)")
            InfoLine("Punto de entrada", "AVmPayload_main (vm_main.h, API 35)")
            InfoLine("API VM Payload", "vm_payload.h de AOSP android-15.0.0_r1")
            InfoLine(
                "Estado del payload en la VM",
                when {
                    logs.payloadReady -> "Listo (AVmPayload_notifyPayloadReady llamado)"
                    logs.payloadStarted -> "Iniciado, esperando señal de listo"
                    else -> "Sin ejecución registrada en los logs"
                },
                if (logs.payloadReady) LabColors.Green else LabColors.Muted,
            )
            InfoLine("Arquitectura del invitado", logs.guestArch ?: "—")
            InfoLine("Memoria del invitado", logs.guestMemory ?: "—")
            InfoLine("Kernel", "Microdroid del APEX com.android.virt (sin kernel personalizado)")
        }

        LabCard("HERRAMIENTAS Y USERLAND") {
            val busybox = when (logs.busyboxDetected) {
                true -> "Detectado en la VM (consola interactiva pendiente, fase 2)"
                false -> "No disponible todavía · se integra en la fase 2 (BusyBox ARM64 + musl)"
                null -> "No integrado todavía · fase 2 (BusyBox ARM64 + musl)"
            }
            InfoLine("BusyBox", busybox, if (logs.busyboxDetected == true) LabColors.Green else LabColors.Amber)
            InfoLine("Shell (sh / ash)", "Pendiente: se integra cuando la sonda de fase 2 confirme permisos y vsock", LabColors.Amber)
            InfoLine("Canal Android ↔ VM", "Sonda AF_VSOCK puerto 5000 + $LAB_CLIENT (modo -c y TTY raw)", LabColors.Cyan)
            InfoLine("Utilidades POSIX (musl)", "Planificadas para la fase 3", LabColors.Amber)
            InfoLine("Gestión de procesos", "Planificada para la fase 5", LabColors.Amber)
            InfoLine("Distribuciones ARM64 (Debian)", "En estudio para la fase 6 (no implementado)", LabColors.Amber)
        }

        LabCard("ALMACENAMIENTO") {
            InfoLine(
                "Almacenamiento cifrado de la VM",
                when (logs.encryptedStorage) {
                    true -> "Configurado (ruta informada por AVmPayload_getEncryptedStoragePath)"
                    false -> "No configurado · usa --storage para activarlo"
                    null -> "Sin datos (la VM no se ha ejecutado con los logs actuales)"
                },
            )
            InfoLine(
                "/data del dispositivo",
                if (report != null) "%.1f GB libres de %.1f GB".format(report.dataFreeGb, report.dataTotalGb) else "—",
            )
            InfoLine("Directorio de la app", state.staged?.baseDir ?: "—")
            InfoLine("Directorio de trabajo de la VM (ADB)", LabRepository.VM_DIR)
            InfoLine("Directorio reservado que NO se usa", "/data/local/tmp/microdroid/<aleatorio>/ (VM de diagnóstico previa)")
        }

        LabCard("HOJA DE RUTA") {
            listOf(
                "Fase 1 · Payload ARM64 funcional dentro de Microdroid (validada en HONOR X5c)",
                "Fase 2 · Sonda previa (actual) y después shell y herramientas BusyBox",
                "Fase 3 · Userland Linux ampliado con musl",
                "Fase 4 · Comunicación bidireccional Android ↔ VM",
                "Fase 5 · Almacenamiento persistente y administración de procesos",
                "Fase 6 · Estudio de compatibilidad con Debian ARM64",
            ).forEachIndexed { index, text ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier
                            .padding(top = 5.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (index == 0) LabColors.Green else LabColors.Outline)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = text,
                        fontSize = 12.sp,
                        color = if (index == 0) LabColors.Text else LabColors.Muted,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Esta versión NO es una VM Debian completa. Es un payload con la sonda de fase 2 " +
                    "(permisos de ejecución, AF_VSOCK, /dev/tty*, --storage); todavía no incluye " +
                    "BusyBox ni shell interactiva.",
                fontSize = 11.sp,
                color = LabColors.Amber,
                lineHeight = 15.sp,
            )
        }

        LabCard("SONDA FASE 2 · PROBE2") {
            val probe = state.logs.probeLines
            Text(
                "Resultados de las 5 comprobaciones previas a BusyBox: ejecución desde el APK, " +
                    "directorios escribibles + memfd, AF_VSOCK 5000, /dev/tty* + PTY y persistencia " +
                    "con --storage. También se sirven por vsock: $LAB_CLIENT <CID> 5000 -c probe.",
                fontSize = 11.sp,
                color = LabColors.Muted,
                lineHeight = 15.sp,
            )
            Spacer(Modifier.height(6.dp))
            MonoBlock(
                text = probe.joinToString("\n"),
                maxHeight = 280.dp,
            )
        }

        LabCard("ÚLTIMAS LÍNEAS DEL PAYLOAD (MICROLAB)") {
            MonoBlock(
                text = logs.payloadLines.takeLast(25).joinToString("\n"),
                maxHeight = 260.dp,
            )
        }

        Spacer(Modifier.height(18.dp))
    }
}

// ---------------------------------------------------------------------------
// 4. Diagnostics
// ---------------------------------------------------------------------------

@Composable
fun DiagnosticsScreen(
    state: LabUiState,
    onRefresh: () -> Unit,
    onClearConsole: () -> Unit,
    onCopy: (String, String) -> Unit,
) {
    val report = state.report
    val logs = state.logs
    ScreenColumn {
        LabCard(
            title = "HIPERVISOR · APEX · PERMISOS",
            trailing = {
                TextButton(onClick = onRefresh) {
                    Text("Reanalizar", color = LabColors.Cyan, fontSize = 12.sp)
                }
            },
        ) {
            if (report == null) {
                Text("Analizando…", color = LabColors.Muted, fontSize = 12.sp)
            } else {
                report.rows.forEachIndexed { index, row ->
                    StatusRowView(row)
                    if (index != report.rows.lastIndex) {
                        HorizontalDivider(color = LabColors.Outline)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Estos datos son los que puede leer una app normal. La información completa del " +
                        "hipervisor se obtiene con 'adb shell /apex/com.android.virt/bin/vm info'.",
                    fontSize = 11.sp,
                    color = LabColors.Muted,
                    lineHeight = 15.sp,
                )
            }
        }

        LabCard(
            title = "CONSOLA DE LA APP",
            trailing = {
                TextButton(onClick = onClearConsole) {
                    Text("Limpiar", color = LabColors.Cyan, fontSize = 12.sp)
                }
            },
        ) {
            MonoBlock(
                text = state.consoleLog.joinToString("\n"),
                maxHeight = 200.dp,
            )
        }

        LabCard("SALIDA DE LA VM · VM.LOG (LOGCAT, ETIQUETA MICROLAB)") {
            MonoBlock(
                text = logs.vmLog.ifEmpty { logs.runOutput },
                maxHeight = 220.dp,
            )
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onCopy("vm.log", logs.vmLog) }) {
                    Text("Copiar vm.log", color = LabColors.Cyan, fontSize = 12.sp)
                }
            }
        }

        LabCard("CONSOLA DEL INVITADO · CONSOLE.LOG (KERNEL)") {
            MonoBlock(text = logs.consoleLog, maxHeight = 170.dp)
        }

        LabCard("REGISTRO DE ERRORES") {
            if (logs.errorLines.isEmpty()) {
                Text(
                    "No hay líneas de error en los logs actuales.",
                    fontSize = 12.sp,
                    color = LabColors.Green,
                )
            } else {
                MonoBlock(
                    text = logs.errorLines.joinToString("\n"),
                    maxHeight = 170.dp,
                )
            }
            Spacer(Modifier.height(6.dp))
            InfoLine(
                "Dónde están los logs en el dispositivo",
                "${LabRepository.VM_DIR}/logs/{vm.log,console.log}",
            )
            InfoLine(
                "Copia local para la app",
                "${LabRepository.APP_EXTERNAL_DIR}/logs/",
            )
        }

        Spacer(Modifier.height(18.dp))
    }
}
