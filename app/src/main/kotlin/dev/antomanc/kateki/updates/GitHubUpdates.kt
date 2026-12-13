package dev.antomanc.kateki.updates

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.DigestOutputStream
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

private const val CONNECT_MS = 10_000
private const val READ_MS = 15_000
private const val MAX_JSON = 512 * 1024L
private const val SECOND_NANOS = 1_000_000_000L
private const val CHECK_SECONDS = 30
private const val DOWNLOAD_SECONDS = 180
private val redirects = setOf(301, 302, 303, 307, 308)

internal fun trustedAsset(location: String): URI {
    val uri = URI.create(location)
    require(uri.scheme == "https" && uri.host == "release-assets.githubusercontent.com")
    require(uri.port == -1 && uri.userInfo == null && uri.fragment == null)
    return uri
}

private fun connection(uri: URI): HttpsURLConnection =
    (uri.toURL().openConnection() as HttpsURLConnection).apply {
        instanceFollowRedirects = false
        useCaches = false
        connectTimeout = CONNECT_MS
        readTimeout = READ_MS
        setRequestProperty("User-Agent", "Kateki-Updates")
        setRequestProperty("Accept-Encoding", "identity")
    }

/** Public endpoint only. No provider client, key, diary, analytics, device or installation identifier. */
internal class GitHubUpdates {
    suspend fun latest(installed: String): StableRelease? {
        val deadline = System.nanoTime() + CHECK_SECONDS * SECOND_NANOS
        val api = connection(URI.create(LATEST))
        try {
            check(api.responseCode == HttpsURLConnection.HTTP_OK)
            val output = ByteArrayOutputStream()
            api.inputStream.use { it.copyBounded(output, MAX_JSON, deadline) }
            return parseLatest(JSONObject(output.toString("UTF-8")), installed)
        } finally {
            api.disconnect()
        }
    }

    /** GitHub redirects the canonical asset once to a signed CDN link. Never forward headers or persist that link. */
    suspend fun download(release: StableRelease, target: File) {
        val deadline = System.nanoTime() + DOWNLOAD_SECONDS * SECOND_NANOS
        val source = connection(URI.create(release.url))
        try {
            if (source.responseCode in redirects) {
                val cdn = connection(trustedAsset(requireNotNull(source.getHeaderField("Location"))))
                try {
                    cdn.receive(release, target, deadline)
                } finally {
                    cdn.disconnect()
                }
            } else {
                source.receive(release, target, deadline)
            }
        } finally {
            source.disconnect()
        }
    }

    private suspend fun HttpsURLConnection.receive(release: StableRelease, target: File, deadline: Long) {
        check(responseCode == HttpsURLConnection.HTTP_OK)
        require(contentLengthLong == -1L || contentLengthLong == release.bytes)
        inputStream.use { source -> target.outputStream().use { verifyStream(source, it, release, deadline) } }
    }
}

internal suspend fun verifyStream(source: InputStream, output: OutputStream, release: StableRelease, deadline: Long) {
    val digest = MessageDigest.getInstance("SHA-256")
    val count = source.copyBounded(DigestOutputStream(output, digest), release.bytes, deadline)
    require(count == release.bytes && digest.digest().toHexString() == release.sha256)
}

private suspend fun InputStream.copyBounded(target: OutputStream, limit: Long, deadline: Long): Long {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        check(System.nanoTime() < deadline)
        val count = read(buffer)
        if (count < 0) return total
        total += count
        require(total <= limit)
        target.write(buffer, 0, count)
    }
}
