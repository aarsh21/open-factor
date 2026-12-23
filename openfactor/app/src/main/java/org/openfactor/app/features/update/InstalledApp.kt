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
    // Android 9 reads the certificates of a file only when the older flag is there too.
    private val flags = PackageManager.GET_SIGNATURES or if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0
    private val info: PackageInfo by lazy { context.packageManager.getPackageInfo(context.packageName, flags) }

    fun neverUpdated() = info.firstInstallTime == info.lastUpdateTime

    fun signedByUs() = info.signers().singleOrNull() == RELEASE_CERTIFICATE

    /** The same app, newer, and signed by the same people. Android checks the signature again; this only says it in plain words first. */
    fun canBecome(file: File): Boolean = read(file)?.let { Copy(info).canBecome(it) } == true

    /** Null when it isn't an app at all. */
    fun read(file: File): Copy? = context.packageManager.getPackageArchiveInfo(file.path, flags)?.let(::Copy)

    /** [signers] is empty when nobody could be made out, which is never good enough. */
    data class Copy(val name: String, val code: Long, val signers: Set<String>) {
        constructor(info: PackageInfo) : this(info.packageName, PackageInfoCompat.getLongVersionCode(info), info.signers())
        fun canBecome(next: Copy) = next.name == name && next.code > code && next.signers.isNotEmpty() && next.signers == signers
    }

    private companion object {
        @Suppress("DEPRECATION")
        fun PackageInfo.signers(): Set<String> = ((if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else null) ?: signatures).orEmpty()
            .map { certificate -> MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()

        /** The public half of the key every release is signed with; see docs/open-factor/RELEASING.md. */
        const val RELEASE_CERTIFICATE = "26d674e28f0df6bfe2fe4a9fc4e2fed332621521d2459331eea645c944e22505"
    }
}
