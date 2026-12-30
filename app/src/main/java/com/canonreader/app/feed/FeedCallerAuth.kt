package com.canonreader.app.feed

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Process
import com.canonreader.app.BuildConfig
import java.security.MessageDigest

/**
 * Verifies that IPC callers to [CanonFeedProvider] are either this app itself or an authorized
 * Lunar Home build signed with its pinned release certificate.
 */
internal object FeedCallerAuth {

    const val LUNAR_HOME_PACKAGE = "com.personal.lunarhome"
    const val LUNAR_HOME_RELEASE_SHA256 =
        "8f14de3831b9ce5d59844f1a4fd02fa4a5c899f424f8cdb7b723d87ba5fc399d"

    private val allowedDigests: Set<String> by lazy {
        buildSet {
            add(LUNAR_HOME_RELEASE_SHA256)
            BuildConfig.EXTRA_LUNAR_HOME_SIGNER_SHA256.takeIf { it.length == 64 }?.let(::add)
        }
    }

    fun requireAuthorizedCaller(context: Context, callingUid: Int = Binder.getCallingUid()) {
        if (!isAuthorizedCaller(context, callingUid)) {
            throw SecurityException("Unauthorized caller UID $callingUid for CanonFeedProvider")
        }
    }

    internal fun isAuthorizedCaller(context: Context, callingUid: Int): Boolean {
        if (callingUid == Process.myUid()) return true
        val pm = context.packageManager
        val packages = runCatching { pm.getPackagesForUid(callingUid) }.getOrNull() ?: return false
        if (LUNAR_HOME_PACKAGE !in packages) return false

        val certs = signingCertSha256s(pm, LUNAR_HOME_PACKAGE)
        if (certs.any { it in allowedDigests }) return true

        // Allow debug-signed Lunar Home only when CanonReader itself is a debug build.
        return BuildConfig.DEBUG
    }

    private fun signingCertSha256s(pm: PackageManager, packageName: String): Set<String> = runCatching {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        signatures.mapTo(mutableSetOf()) { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }.getOrDefault(emptySet())
}
