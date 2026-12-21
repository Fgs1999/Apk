package com.microlinux.avflab.shizuku

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.Process
import androidx.annotation.Keep
import java.io.File

@Keep
class UserService @JvmOverloads constructor(context: Context? = null) : Service() {

    private val vmBin = "/apex/com.android.virt/bin/vm"
    private val vmDir = "/data/local/tmp/microlinux-lab"
    private val appDir = "/sdcard/Android/data/com.microlinux.avflab/files"
    private val clientName = "microlab-client"

    private val binder = object : IShizukuUserService.Stub() {
        override fun destroy() {
            System.exit(0)
        }

        override fun prepareFiles(): String {
            return execShell(
                "set -e\n" +
                    "DIR=$vmDir\n" +
                    "APP=$appDir\n" +
                    "mkdir -p \"\$DIR/logs\"\n" +
                    "chmod 700 \"\$DIR\" 2>/dev/null || true\n" +
                    "cp \"\$APP/payload/Microdroid-Payload.apk\" \"\$DIR/Microdroid-Payload.apk\"\n" +
                    "cp \"\$APP/scripts/$clientName\" \"\$DIR/$clientName\"\n" +
                    "chmod 644 \"\$DIR/Microdroid-Payload.apk\"\n" +
                    "chmod 755 \"\$DIR/$clientName\"\n" +
                    "[ -s \"\$DIR/instance_id\" ] || rm -f \"\$DIR/instance_id\"\n" +
                    "echo PREPARED"
            )
        }

        override fun createIdsig(): String {
            return execShell("$vmBin create-idsig $vmDir/Microdroid-Payload.apk $vmDir/payload.idsig")
        }

        override fun startVm(memMib: Int, storageMib: Int): String {
            val storageFlags = if (storageMib > 0) {
                " --storage $vmDir/storage.img --storage-size ${storageMib * 1024 * 1024}"
            } else {
                ""
            }
            val cmd = "set -e\n" +
                "[ -s $vmDir/instance_id ] || rm -f $vmDir/instance_id\n" +
                "nohup $vmBin run-app --name MicrodroidLinuxLab --mem $memMib --debug full " +
                "--log $vmDir/logs/vm.log --console $vmDir/logs/console.log" +
                storageFlags +
                " --config-path assets/vm_config.json --instance-id-file $vmDir/instance_id " +
                "$vmDir/Microdroid-Payload.apk $vmDir/payload.idsig $vmDir/instance.img " +
                "> $vmDir/logs/run.log 2>&1 < /dev/null &\n" +
                "echo STARTED"
            return execShell(cmd)
        }

        override fun listVm(): String {
            return execShell("$vmBin list")
        }

        override fun runProbe(command: String): String {
            val cid = detectCid()
            if (cid == null) return "ERROR: CID not found. Start the VM first."
            val safe = command.replace("'", "'\\''")
            return execShell("$vmDir/$clientName $cid 5000 -c '$safe'")
        }

        override fun copyLogs(): String {
            return execShell(
                "set -e\n" +
                    "mkdir -p $appDir/logs\n" +
                    "cp $vmDir/logs/run.log $appDir/logs/run.log 2>/dev/null || true\n" +
                    "cp $vmDir/logs/vm.log $appDir/logs/vm.log 2>/dev/null || true\n" +
                    "cp $vmDir/logs/console.log $appDir/logs/console.log 2>/dev/null || true\n" +
                    "CID=\$(grep -o 'with CID [0-9]*' $vmDir/logs/run.log 2>/dev/null | tail -1 | awk '{print \$3}')\n" +
                    "[ -n \"\$CID\" ] && echo \"\$CID\" > $appDir/logs/cid.txt\n" +
                    "echo COPIED"
            )
        }

        override fun stopVm(): String {
            return execShell("pkill -TERM -f 'com.android.virt/bin/vm run-app' || true; echo STOPPED")
        }

        override fun preflight(): String {
            val hyp = readProp("ro.boot.hypervisor.vm.supported")
            val node = when {
                File("/dev/gzvm").exists() -> "/dev/gzvm"
                File("/dev/kvm").exists() -> "/dev/kvm"
                File("/dev/gunyah").exists() -> "/dev/gunyah"
                else -> ""
            }
            val info = execShell("$vmBin info")
            return buildString {
                appendLine("PREFLIGHT")
                appendLine("hypervisor.vm.supported=$hyp")
                appendLine("hypervisor node=${node.ifEmpty { "MISSING" }}")
                appendLine("vm info:")
                appendLine(info)
                if (hyp != "1") appendLine("WARN: hypervisor.vm.supported != 1")
                if (node.isEmpty()) appendLine("WARN: no /dev/kvm, /dev/gzvm or /dev/gunyah")
            }.trimEnd()
        }

        override fun vmAlive(): Boolean {
            val out = execShell("pgrep -f 'com.android.virt/bin/vm run-app' || true")
            return out.trim().isNotEmpty() && !out.startsWith("ERROR")
        }

        override fun getServiceVersion(): Int = 1

        private fun readProp(key: String): String {
            return try {
                val clazz = Class.forName("android.os.SystemProperties")
                val method = clazz.getMethod("get", String::class.java, String::class.java)
                val value = method.invoke(null, key, "") as? String
                value?.trim().orEmpty()
            } catch (e: Exception) {
                ""
            }
        }

        private fun detectCid(): String? {
            val fromList = execShell("$vmBin list")
            val m = Regex("CID\\s+(\\d+)").find(fromList)
                ?: Regex("(\\d{4,})").find(fromList)
            if (m != null) return m.groupValues[1]
            val runLog = File("$vmDir/logs/run.log")
            if (runLog.isFile) {
                val text = runLog.readText()
                val m2 = Regex("with CID (\\d+)").findAll(text).lastOrNull()
                if (m2 != null) return m2.groupValues[1]
            }
            return null
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun execShell(cmd: String): String {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
            val stdout = process.inputStream.bufferedReader().readText()
            val stderr = process.errorStream.bufferedReader().readText()
            process.waitFor()
            buildString {
                if (stdout.isNotBlank()) append(stdout.trimEnd())
                if (stderr.isNotBlank()) {
                    if (isNotEmpty()) append("\n")
                    append("STDERR: ")
                    append(stderr.trimEnd())
                }
                if (isEmpty()) append("(sin salida)")
            }
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
    }
}
