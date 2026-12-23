package com.andrerinas.openheadunit.embed

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.view.Surface
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Bound AIDL service exposing [HeadUnitEmbedBridge] to trusted host launchers (e.g. `app.vela`).
 */
class HeadUnitEmbedService : Service() {

    private val allowedPackages = setOf(
        "app.vela",
        "com.andrerinas.headunitrevived"
    )

    private val binder = object : IHeadUnitEmbedService.Stub() {
        override fun attachSurface(surface: Surface?, width: Int, height: Int, densityDpi: Int): Boolean {
            enforceCaller()
            return HeadUnitEmbedBridge.attachSurface(applicationContext, surface, width, height, densityDpi)
        }

        override fun resizeSurface(width: Int, height: Int, densityDpi: Int): Boolean {
            enforceCaller()
            return HeadUnitEmbedBridge.resizeSurface(applicationContext, width, height, densityDpi)
        }

        override fun detachSurface() {
            enforceCaller()
            HeadUnitEmbedBridge.detachSurface(applicationContext)
        }

        override fun sendTouch(
            action: Int,
            actionIndex: Int,
            pointerIds: IntArray?,
            xs: FloatArray?,
            ys: FloatArray?,
            eventTime: Long
        ): Boolean {
            enforceCaller()
            return HeadUnitEmbedBridge.sendTouch(
                applicationContext, action, actionIndex, pointerIds, xs, ys, eventTime
            )
        }

        override fun getSessionState(): String {
            enforceCaller()
            return HeadUnitEmbedBridge.currentSessionState()
        }

        override fun registerCallback(callback: IHeadUnitEmbedCallback?) {
            enforceCaller()
            HeadUnitEmbedBridge.registerCallback(callback)
        }

        override fun unregisterCallback(callback: IHeadUnitEmbedCallback?) {
            enforceCaller()
            HeadUnitEmbedBridge.unregisterCallback(callback)
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        AppLog.i("HeadUnitEmbedService: onBind action=${intent?.action}")
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        AppLog.i("HeadUnitEmbedService: onUnbind -> detaching embed surface")
        HeadUnitEmbedBridge.detachSurface(applicationContext)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        HeadUnitEmbedBridge.detachSurface(applicationContext)
        super.onDestroy()
    }

    private fun enforceCaller() {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return

        val pm = packageManager
        val packages = pm.getPackagesForUid(uid) ?: emptyArray()
        if (packages.any { it in allowedPackages || it == packageName }) return

        val sameSig = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.checkSignatures(Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH
        } else {
            @Suppress("DEPRECATION")
            pm.checkSignatures(packageName, packages.firstOrNull() ?: "") == PackageManager.SIGNATURE_MATCH
        }
        if (sameSig) return

        throw SecurityException("Caller uid=$uid (${packages.joinToString()}) is not authorized for HeadUnitEmbedService")
    }
}
