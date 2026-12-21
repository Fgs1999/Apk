package com.microlinux.avflab.core

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import com.microlinux.avflab.BuildConfig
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

    @Volatile
    var lastBindError: String = ""
        private set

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
        if (!ping()) {
            lastBindError = "Shizuku binder no responde (pingBinder=false). Inicia Shizuku."
            Log.e(TAG, lastBindError)
            return false
        }
        if (isPreV11()) {
            lastBindError = "Shizuku demasiado antiguo (pre-v11)."
            Log.e(TAG, lastBindError)
            return false
        }
        if (!hasPermission()) {
            lastBindError = "Shizuku no autorizado (checkSelfPermission != GRANTED)."
            Log.e(TAG, lastBindError)
            return false
        }
        val component = ComponentName(context.packageName, UserService::class.java.name)
        val args = Shizuku.UserServiceArgs(component)
            .daemon(false)
            .processNameSuffix("service")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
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
            val connected = latch.await(15, TimeUnit.SECONDS)
            if (!connected || service == null) {
                lastBindError = "Timeout (15s) esperando onServiceConnected. Shizuku v=${version()}, binder=${ping()}, permiso=${hasPermission()}."
                Log.e(TAG, lastBindError)
                service = null
                return false
            }
            lastBindError = ""
            true
        } catch (e: Exception) {
            lastBindError = "${e.javaClass.simpleName}: ${e.message} (Shizuku v=${version()}, binder=${ping()})"
            Log.e(TAG, lastBindError, e)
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
    fun preflight(): String = call { preflight() }
    fun vmAlive(): Boolean = runCatching { service?.vmAlive() ?: false }.getOrDefault(false)

    private fun call(block: IShizukuUserService.() -> String): String {
        val s = svc() ?: return "ERROR: servicio Shizuku no vinculado."
        return try {
            s.block()
        } catch (e: RemoteException) {
            "ERROR: ${e.javaClass.simpleName}: ${e.message}"
        } catch (e: Exception) {
            "ERROR: ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    companion object {
        private const val TAG = "ShizukuVmController"
    }
}