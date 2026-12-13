package dev.antomanc.kateki.updates

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

internal const val PACKAGE = "dev.antomanc.kateki"

internal data class PackageFacts(
    val name: String,
    val version: String,
    val code: Long,
    val minimumSdk: Int,
    val signers: Set<String>,
)

internal fun compatible(installed: PackageFacts, candidate: PackageFacts, release: StableRelease, sdk: Int): Boolean =
    installed.name == PACKAGE &&
        candidate.name == PACKAGE &&
        candidate.version == release.version &&
        isUpgrade(candidate.version, installed.version) &&
        candidate.code > installed.code &&
        candidate.minimumSdk <= sdk &&
        installed.signers.isNotEmpty() &&
        installed.signers == candidate.signers

private fun PackageInfo.facts(): PackageFacts {
    val certificates = requireNotNull(signingInfo?.apkContentsSigners)
    val hashes = certificates.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHexString() }
    val minimumSdk = requireNotNull(applicationInfo).minSdkVersion
    return PackageFacts(packageName, requireNotNull(versionName), longVersionCode, minimumSdk, hashes.toSet())
}

/** Verify the currently installed signer, not a certificate named in the release metadata. Android checks again at install. */
internal fun Context.verifyArchive(file: File, release: StableRelease) {
    val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
    val installed = packageManager.getPackageInfo(packageName, flags).facts()
    val candidate = requireNotNull(packageManager.getPackageArchiveInfo(file.absolutePath, flags)).facts()
    require(compatible(installed, candidate, release, Build.VERSION.SDK_INT))
}
