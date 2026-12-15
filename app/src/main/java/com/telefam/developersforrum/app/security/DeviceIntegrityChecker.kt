package com.telefam.developersforrum.app.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

data class DeviceIntegrityReport(
    val riskLevel: String,
    val suspectedTamper: Boolean,
    val integrityToken: String?
)

class DeviceIntegrityChecker(private val context: Context) {

    suspend fun evaluate(): DeviceIntegrityReport {
        val suspectedTamper = detectRootOrTamper()
        val token = requestPlayIntegrityToken()
        val riskLevel = when {
            suspectedTamper -> "ROOTED"
            token == null -> "UNVERIFIED_PLAY_SERVICES"
            else -> "TRUSTED"
        }
        return DeviceIntegrityReport(
            riskLevel = riskLevel,
            suspectedTamper = suspectedTamper,
            integrityToken = token
        )
    }

    internal fun detectRootOrTamper(): Boolean {
        val suPaths = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/data/local/xbin/su",
            "/data/local/bin/su",
            "/data/local/su",
            "/su/bin/su"
        )
        if (suPaths.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
            return true
        }
        val tags = Build.TAGS
        if (tags != null && tags.contains("test-keys")) {
            return true
        }
        val isReleaseDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 &&
            !com.telefam.developersforrum.app.BuildConfig.DEBUG
        if (isReleaseDebuggable) {
            return true
        }
        return false
    }

    private suspend fun requestPlayIntegrityToken(): String? = suspendCancellableCoroutine { cont ->
        try {
            val standardManager: StandardIntegrityManager = IntegrityManagerFactory.createStandard(context.applicationContext)
            standardManager.prepareIntegrityToken(
                StandardIntegrityManager.PrepareIntegrityTokenRequest.builder().build()
            ).addOnSuccessListener { provider ->
                provider.request(
                    StandardIntegrityManager.StandardIntegrityTokenRequest.builder().build()
                ).addOnSuccessListener { response ->
                    if (cont.isActive) cont.resume(response.token())
                }.addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
            }.addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }
}
