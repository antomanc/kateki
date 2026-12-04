package dev.antomanc.kateki.core.data.nutrition

import android.content.Context
import java.io.File
import java.util.zip.CRC32

/**
 * SQLite cannot open a file inside the APK, so the asset is copied to `noBackupFilesDir`
 * (it is derived data, never backed up) and copied again whenever an update changes it.
 */
object NutritionCoreAsset {
    private const val ASSET = "nutrition_core.db"

    fun path(context: Context): String {
        val target = File(context.noBackupFilesDir, ASSET)
        val bytes = context.assets.open(ASSET).use { it.readBytes() }
        if (!target.exists() || target.crc32() != CRC32().apply { update(bytes) }.value) {
            val temp = File(target.parentFile, "$ASSET.tmp")
            temp.writeBytes(bytes)
            check(temp.renameTo(target)) { "Could not install $ASSET" }
        }
        return target.absolutePath
    }

    private fun File.crc32(): Long = CRC32().apply { update(readBytes()) }.value
}
