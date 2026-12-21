package com.microlinux.avflab.core

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.io.File

/** Visual state of a diagnostic row. */
enum class CheckState { OK, WARN, ERROR, INFO }

data class StatusRow(
    val label: String,
    val value: String,
    val state: CheckState = CheckState.INFO,
    val detail: String? = null,
)

/**
 * Snapshot of what a normal (non-root, non-system) Android app can observe on
 * the device. Nothing here changes system state.
 */
data class DeviceReport(
    val avfFeature: Boolean,
    val hypervisorFlag: String,
    val hypervisorVersion: String,
    val gzvmPresent: Boolean,
    val gzvmReadable: Boolean,
    val kvmPresent: Boolean,
    val gunyahPresent: Boolean,
    val hypervisorNodePresent: Boolean,
    val vfioPresent: Boolean,
    val arch: String,
    val microdroidState: String,
    val apexVersion: String,
    val vmBinaryPresent: Boolean,
    val vmBinaryExecutable: Boolean,
    val deviceLabel: String,
    val androidLabel: String,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val dataTotalGb: Double,
    val dataFreeGb: Double,
    val appUid: Int,
    val isRoot: Boolean,
    val selinuxEnforce: String,
    val manageVmPermission: Boolean,
    val tmpWritable: Boolean,
    val rows: List<StatusRow>,
)

object DeviceProbe {

    private const val AVF_FEATURE = "android.software.virtualization_framework"
    private const val VIRT_APEX = "com.android.virt"
    private const val VM_BIN = "/apex/com.android.virt/bin/vm"
    private const val MICRODROID_KERNEL = "/apex/com.android.virt/etc/fs/microdroid_kernel"

    fun collect(context: Context): DeviceReport {
        val pm = context.packageManager

        val avfFeature = runCatching { pm.hasSystemFeature(AVF_FEATURE) }.getOrDefault(false)
        val hypervisorFlag = readProp("ro.boot.hypervisor.vm.supported")
        val hypervisorVersion = listOf(
            readProp("ro.hypervisor.version"),
            readProp("ro.boot.hypervisor.version"),
            readProp("ro.boot.hypervisor.vendor"),
        ).firstOrNull { it.isNotEmpty() }.orEmpty()

        val gzvm = File("/dev/gzvm")
        val gzvmPresent = gzvm.exists()
        val gzvmReadable = runCatching { gzvm.exists() && gzvm.canRead() }.getOrDefault(false)
        val kvmPresent = File("/dev/kvm").exists()
        val gunyahPresent = File("/dev/gunyah").exists()
        val hypervisorNodePresent = gzvmPresent || kvmPresent || gunyahPresent
        val vfioPresent = File("/dev/vfio/vfio").exists()

        val arch = Build.SUPPORTED_64_BIT_ABIS.firstOrNull()
            ?: Build.SUPPORTED_ABIS.firstOrNull()
            ?: "desconocida"

        val vmBinary = File(VM_BIN)
        val vmBinaryPresent = vmBinary.exists()
        val vmBinaryExecutable = runCatching { vmBinary.exists() && vmBinary.canExecute() }.getOrDefault(false)
        val microdroidKernel = File(MICRODROID_KERNEL).exists()
        val microdroidState = when {
            !avfFeature -> "No disponible (falta android.software.virtualization_framework)"
            vmBinaryPresent && microdroidKernel -> "Disponible (vm + kernel Microdroid en el APEX)"
            vmBinaryPresent -> "Parcial (binario vm presente; kernel Microdroid no visible)"
            else -> "No verificable desde la app"
        }

        val apexVersion = apexVersion(pm)

        val deviceLabel = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val androidLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

        val mem = ActivityManager.MemoryInfo()
        runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mem)
        }
        val totalRamMb = mem.totalMem / (1024 * 1024)
        val availableRamMb = mem.availMem / (1024 * 1024)

        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val dataTotalGb = stat?.let { it.totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0) } ?: 0.0
        val dataFreeGb = stat?.let { it.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0) } ?: 0.0

        val appUid = runCatching { android.os.Process.myUid() }.getOrDefault(-1)
        val isRoot = appUid == 0

        val selinuxEnforce = runCatching {
            val f = File("/sys/fs/selinux/enforce")
            if (f.exists() && f.canRead()) {
                when (f.readText().trim()) {
                    "1" -> "Enforcing (1)"
                    "0" -> "Permissive (0)"
                    else -> "Valor desconocido"
                }
            } else {
                "No verificable desde la app (usar ADB: getprop ro.boot.selinux)"
            }
        }.getOrDefault("No verificable desde la app")

        val manageVmPermission = runCatching {
            context.checkSelfPermission("android.permission.MANAGE_VIRTUAL_MACHINE") ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        val tmpWritable = runCatching { File("/data/local/tmp").canWrite() }.getOrDefault(false)

        val rows = buildList {
            add(
                StatusRow(
                    label = "Característica AVF",
                    value = if (avfFeature) "Presente" else "Ausente",
                    state = if (avfFeature) CheckState.OK else CheckState.ERROR,
                    detail = AVF_FEATURE,
                )
            )
            add(
                StatusRow(
                    label = "Hypervisor (prop)",
                    value = hypervisorFlag.ifEmpty { "no legible" },
                    state = when {
                        hypervisorFlag == "1" -> CheckState.OK
                        hypervisorFlag.isEmpty() -> CheckState.WARN
                        else -> CheckState.ERROR
                    },
                    detail = "ro.boot.hypervisor.vm.supported",
                )
            )
            add(
                StatusRow(
                    label = "Hypervisor (versión)",
                    value = hypervisorVersion.ifEmpty { "no declarada por el firmware" },
                    state = if (hypervisorVersion.isNotEmpty()) CheckState.OK else CheckState.WARN,
                )
            )
            add(
                StatusRow(
                    label = "/dev/gzvm (GenieZone)",
                    value = when {
                        !gzvmPresent -> "No existe"
                        gzvmReadable -> "Existe y es legible"
                        else -> "Existe (no legible por la app: normal)"
                    },
                    state = if (gzvmPresent) CheckState.OK else CheckState.WARN,
                )
            )
            add(
                StatusRow(
                    label = "/dev/kvm",
                    value = if (kvmPresent) "Existe" else "No existe (normal en GenieZone)",
                    state = CheckState.INFO,
                )
            )
            add(
                StatusRow(
                    label = "VFIO",
                    value = if (vfioPresent) "Presente" else "No soportado / ausente",
                    state = CheckState.INFO,
                )
            )
            add(
                StatusRow(
                    label = "Arquitectura",
                    value = Build.SUPPORTED_ABIS.joinToString(", "),
                    state = if (arch.startsWith("arm64")) CheckState.OK else CheckState.WARN,
                    detail = "ABI principal: $arch",
                )
            )
            add(
                StatusRow(
                    label = "Microdroid",
                    value = microdroidState,
                    state = when {
                        microdroidState.startsWith("Disponible") -> CheckState.OK
                        microdroidState.startsWith("Parcial") -> CheckState.WARN
                        else -> CheckState.ERROR
                    },
                )
            )
            add(
                StatusRow(
                    label = "APEX $VIRT_APEX",
                    value = apexVersion,
                    state = if (apexVersion == "no detectado") CheckState.WARN else CheckState.OK,
                )
            )
            add(
                StatusRow(
                    label = "Binario vm",
                    value = when {
                        !vmBinaryPresent -> "No visible en el APEX"
                        vmBinaryExecutable -> "Visible y ejecutable"
                        else -> "Visible (la app no puede ejecutarlo: SELinux/UID)"
                    },
                    state = if (vmBinaryPresent) CheckState.OK else CheckState.WARN,
                    detail = VM_BIN,
                )
            )
            add(
                StatusRow(
                    label = "RAM",
                    value = "$availableRamMb MiB libres de $totalRamMb MiB",
                    state = CheckState.INFO,
                )
            )
            add(
                StatusRow(
                    label = "Almacenamiento /data",
                    value = "%.1f GB libres de %.1f GB".format(dataFreeGb, dataTotalGb),
                    state = CheckState.INFO,
                )
            )
            add(
                StatusRow(
                    label = "Dispositivo",
                    value = "$deviceLabel · $androidLabel",
                    state = CheckState.INFO,
                )
            )
            add(
                StatusRow(
                    label = "SELinux",
                    value = selinuxEnforce,
                    state = CheckState.INFO,
                )
            )
            add(
                StatusRow(
                    label = "Permiso MANAGE_VIRTUAL_MACHINE",
                    value = if (manageVmPermission) "Concedido" else "No concedido (no se solicita)",
                    state = CheckState.INFO,
                )
            )
            add(
                StatusRow(
                    label = "UID de la app / root",
                    value = "UID $appUid · ${if (isRoot) "root" else "sin root"}",
                    state = if (isRoot) CheckState.ERROR else CheckState.OK,
                )
            )
            add(
                StatusRow(
                    label = "/data/local/tmp escribible por la app",
                    value = if (tmpWritable) "Sí" else "No (la app no escribe ahí; lo hace ADB)",
                    state = CheckState.INFO,
                )
            )
        }

        return DeviceReport(
            avfFeature = avfFeature,
            hypervisorFlag = hypervisorFlag,
            hypervisorVersion = hypervisorVersion,
            gzvmPresent = gzvmPresent,
            gzvmReadable = gzvmReadable,
            kvmPresent = kvmPresent,
            gunyahPresent = gunyahPresent,
            hypervisorNodePresent = hypervisorNodePresent,
            vfioPresent = vfioPresent,
            arch = arch,
            microdroidState = microdroidState,
            apexVersion = apexVersion,
            vmBinaryPresent = vmBinaryPresent,
            vmBinaryExecutable = vmBinaryExecutable,
            deviceLabel = deviceLabel,
            androidLabel = androidLabel,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            dataTotalGb = dataTotalGb,
            dataFreeGb = dataFreeGb,
            appUid = appUid,
            isRoot = isRoot,
            selinuxEnforce = selinuxEnforce,
            manageVmPermission = manageVmPermission,
            tmpWritable = tmpWritable,
            rows = rows,
        )
    }

    private fun apexVersion(pm: PackageManager): String {
        runCatching {
            val info = pm.getPackageInfo(VIRT_APEX, 0)
            val name = info.versionName
            if (!name.isNullOrBlank()) return "com.android.virt $name"
        }
        // Fallback: look for the APEX directory name, for example
        // /apex/com.android.virt@350000000
        runCatching {
            val apexRoot = File("/apex")
            val entry = apexRoot.list()?.firstOrNull { it.startsWith(VIRT_APEX) }
            if (entry != null && entry != VIRT_APEX) return "APEX montado: $entry"
        }
        return if (File("/apex/$VIRT_APEX").exists()) "com.android.virt presente (versión no legible)" else "no detectado"
    }

    /** Reads a system property without shell access; falls back to getprop. */
    private fun readProp(key: String): String {
        runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            val value = method.invoke(null, key, "") as? String
            if (!value.isNullOrBlank()) return value.trim()
        }
        runCatching {
            val process = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
            val text = process.inputStream.bufferedReader().use { it.readText() }.trim()
            runCatching { process.waitFor() }
            if (text.isNotEmpty()) return text
        }
        return ""
    }
}
