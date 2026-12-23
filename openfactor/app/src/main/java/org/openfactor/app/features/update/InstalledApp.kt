package org.openfactor.app

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.security.MessageDigest

/** What Android knows about the copy of the app that is running. */
internal class InstalledApp(private val context: Context) {
    @Suppress("DEPRECATION")
    private val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    private val info: PackageInfo by lazy { context.packageManager.getPackageInfo(context.packageName, flags) }

    fun neverUpdated() = info.firstInstallTime == info.lastUpdateTime

    fun signedByUs() = info.signers().singleOrNull() == RELEASE_CERTIFICATE

    /** The same app, newer, and signed by the same people. Android checks the signature again; this only says it in plain words first. */
    fun canBecome(file: File): Boolean {
        val next = context.packageManager.getPackageArchiveInfo(file.path, flags) ?: return false
        return next.packageName == context.packageName && PackageInfoCompat.getLongVersionCode(next) > PackageInfoCompat.getLongVersionCode(info) &&
            next.signers().let { it.isEmpty() || it == info.signers() }
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.signers(): Set<String> = (if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures).orEmpty()
        .map { certificate -> MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()

    private companion object {
        /** The public half of the key every release is signed with; see docs/open-factor/RELEASING.md. */
        const val RELEASE_CERTIFICATE = "26d674e28f0df6bfe2fe4a9fc4e2fed332621521d2459331eea645c944e22505"
    }
}
