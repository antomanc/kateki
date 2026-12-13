package dev.antomanc.kateki.updates

import org.json.JSONObject

internal const val REPOSITORY = "https://github.com/antomanc/kateki"
internal const val LATEST = "https://api.github.com/repos/antomanc/kateki/releases/latest"
internal const val MAX_APK = 96L * 1024 * 1024

private val versionPattern = Regex("""(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})""")
private val digestPattern = Regex("sha256:[0-9a-f]{64}")

/** Only stable tags are candidates. A stable of the same version supersedes an installed beta. */
internal fun isUpgrade(candidate: String, installed: String): Boolean {
    val current = installed.substringBefore('-')
    if (!versionPattern.matches(candidate) || !versionPattern.matches(current) || candidate.startsWith("0.")) return false
    val newer = candidate.split('.').map(String::toInt)
    val existing = current.split('.').map(String::toInt)
    val difference = newer.indices.firstOrNull { newer[it] != existing[it] }
    return if (difference != null) newer[difference] > existing[difference] else '-' in installed
}

/** No URL, filename or markup supplied by a response or preference is ever opened. */
internal data class StableRelease(
    val version: String,
    val bytes: Long,
    val sha256: String,
) {
    init {
        require(versionPattern.matches(version) && !version.startsWith("0."))
        require(bytes in 1..MAX_APK && digestPattern.matches("sha256:$sha256"))
    }

    val url: String get() = "$REPOSITORY/releases/download/v$version/kateki-$version.apk"
    val notes: String get() = "$REPOSITORY/releases/tag/v$version"
}

/** Bad metadata must never be shown as “up to date”. Match the exact release workflow, not an arbitrary APK. */
internal fun parseLatest(json: JSONObject, installed: String): StableRelease? {
    require(json.get("draft") == false && json.get("prerelease") == false)
    val tag = json.getString("tag_name")
    val version = tag.removePrefix("v")
    require(tag.startsWith("v") && versionPattern.matches(version) && !version.startsWith("0."))
    val assets = json.getJSONArray("assets")
    val apk =
        (0 until assets.length())
            .map { assets.getJSONObject(it) }
            .single { it.getString("name") == "kateki-$version.apk" }
    val digest = apk.getString("digest")
    require(digestPattern.matches(digest) && apk.getString("state") == "uploaded")
    val size = apk.get("size")
    require(size is Long || size is Int)
    val release = StableRelease(version, (size as Number).toLong(), digest.substringAfter(':'))
    require(apk.getString("browser_download_url") == release.url)
    return release.takeIf { isUpgrade(version, installed) }
}
