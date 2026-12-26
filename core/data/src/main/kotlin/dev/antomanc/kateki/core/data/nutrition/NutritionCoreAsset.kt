package dev.antomanc.kateki.core.data.nutrition

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32

/**
 * SQLite cannot open a file inside the APK, so the asset is copied to `noBackupFilesDir`
 * (it is derived data, never backed up) and copied again whenever an update changes it.
 * A stamp beside the copy records the asset's length and CRC-32, so a start that finds them
 * unchanged streams the asset once through a small buffer and never reads the copy.
 */
object NutritionCoreAsset {
    private const val ASSET = "nutrition_core.db"
    private const val BUFFER_BYTES = 16 * 1024

    fun path(context: Context): String {
        val dir = context.noBackupFilesDir
        val target = File(dir, ASSET)
        val pkgStamp = File(dir, "$ASSET.pkg")
        val pkgKey = packageFingerprint(context)
        if (isInstalledForPackage(target, pkgStamp, pkgKey)) {
            return target.absolutePath
        }
        val installed = install(dir) { context.assets.open(ASSET) }
        if (pkgKey != null) {
            try {
                pkgStamp.writeText(pkgKey)
            } catch (_: java.io.IOException) {
                // Best-effort fast-path stamp; CRC fallback still works on next start.
            }
        }
        return installed.absolutePath
    }

    private fun isInstalledForPackage(
        target: File,
        pkgStamp: File,
        pkgKey: String?,
    ): Boolean {
        if (pkgKey == null || !target.isFile || target.length() <= 0L) return false
        return pkgStamp.isFile && pkgStamp.readText() == pkgKey
    }

    private fun packageFingerprint(context: Context): String? =
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.longVersionCode}:${info.lastUpdateTime}"
        }.getOrNull()

    /** The installed copy in [directory], copied from [open] when missing or different. */
    internal fun install(
        directory: File,
        open: () -> InputStream,
    ): File {
        val target = File(directory, ASSET)
        val stamp = File(directory, "$ASSET.stamp")
        val asset = open().use { stampOf(it) }
        val installed = stamp.takeIf { it.exists() }?.readText()
        if (target.length() != asset.length || installed != asset.text) {
            val temp = File(directory, "$ASSET.tmp")
            open().use { input -> temp.outputStream().use { input.copyTo(it, BUFFER_BYTES) } }
            // The stamp goes first: a stale stamp beside a new copy only costs one more copy.
            stamp.delete()
            check(temp.renameTo(target)) { "Could not install $ASSET" }
            stamp.writeText(asset.text)
        }
        return target
    }

    private class Stamp(
        val length: Long,
        crc: Long,
    ) {
        val text = "$length:$crc"
    }

    private fun stampOf(input: InputStream): Stamp {
        val crc = CRC32()
        val buffer = ByteArray(BUFFER_BYTES)
        var length = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            crc.update(buffer, 0, read)
            length += read
        }
        return Stamp(length, crc.value)
    }
}
