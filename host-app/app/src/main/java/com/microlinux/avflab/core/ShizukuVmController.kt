package com.microlinux.avflab.core

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.RemoteException
import com.microlinux.avflab.shizuku.IShizukuUserService
import com.microlinux.avflab.shizuku.UserService
import kotlinx.coroutines.suspendCancellableCoroutine
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class ShizukuVmController(private val context: Context) {

    private var service: IShizukuUserService? = null
    private var connection: ServiceConnection? = null

    val serviceVersion: Int
        get() = runCatching { service?.serviceVersion ?: -1 }.getOrDefault(-1)

    fun ping(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun isPreV11(): Boolean = runCatching { Shizuku.isPreV11() }.getOrDefault(true)

    fun version(): Int = runCatching { Shizuku.getVersion() }.getOrDefault(-1)

    fun hasPermission(): Boolean {
        if (!ping()) return false
        if (isPreV11()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestPermission(requestCode: Int) {
        if (!isPreV11()) {
            runCatching { Shizuku.requestPermission(requestCode) }
        }
    }

    fun addPermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.addRequestPermissionResultListener(listener) }
    }

    fun removePermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
    }

    suspend fun bind(): Boolean {
        if (service != null) return true
        if (!hasPermission()) return false
        val component = ComponentName(context.packageName, UserService::class.java.name)
        val args = Shizuku.UserServiceArgs(component)
            .daemon(false)
            .processNameSuffix("service")
            .debuggable(false)
            .version(1)
        val latch = CountDownLatch(1)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = IShizukuUserService.Stub.asInterface(binder)
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        connection = conn
        return try {
            Shizuku.bindUserService(args, conn)
            latch.await(15, TimeUnit.SECONDS)
            service != null
        } catch (e: Exception) {
            service = null
            false
        }
    }

    fun unbind() {
        val conn = connection ?: return
        val args = runCatching {
            Shizuku.UserServiceArgs(ComponentName(context.packageName, UserService::class.java.name))
        }.getOrNull()
        if (args != null) {
            runCatching { Shizuku.unbindUserService(args, conn, true) }
        }
        connection = null
        service = null
    }

    private fun svc(): IShizukuUserService? = service

    fun prepareFiles(): String = call { prepareFiles() }
    fun createIdsig(): String = call { createIdsig() }
    fun startVm(memMib: Int, storageMib: Int): String = call { startVm(memMib, storageMib) }
    fun listVm(): String = call { listVm() }
    fun runProbe(command: String): String = call { runProbe(command) }
    fun copyLogs(): String = call { copyLogs() }
    fun stopVm(): String = call { stopVm() }

    private fun call(block: IShizukuUserService.() -> String): String {
        val s = svc() ?: return "ERROR: servicio Shizuku no vinculado."
        return try {
            s.block()
        } catch (e: RemoteException) {
            "ERROR: ${e.message}"
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
    }
}
