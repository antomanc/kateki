package dev.antomanc.kateki.updates

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

internal class ReleaseSafetyTest {
    private val payload = "signed-sample".encodeToByteArray()
    private val digest = MessageDigest.getInstance("SHA-256").digest(payload).toHexString()
    private val release = StableRelease("2.0.0", payload.size.toLong(), digest)
    private val current = PackageFacts(PACKAGE, "1.9.9", 56, 34, setOf("present"))
    private val candidate = current.copy(version = release.version, code = 57)

    @Test
    fun stableChannelsCompareNumbersRatherThanStrings() {
        assertThat(isUpgrade("1.10.0", "1.9.12")).isTrue()
        assertThat(isUpgrade("1.3.2", "1.3.2-beta.8")).isTrue()
        assertThat(isUpgrade("1.3.2", "1.3.2")).isFalse()
        assertThat(isUpgrade("1.3.2", "1.3.3-beta")).isFalse()
        listOf("0.4.0", "1.0", "2.0.0-beta", "03.0.1", "99999999999.0.0", "1.0.0/extra").forEach {
            assertThat(isUpgrade(it, "0.1.0")).isFalse()
        }
    }

    @Test
    fun allowOnlyPublicGitHubAssetOrigin() {
        val cdn = "release-assets.githubusercontent.com"
        assertThat(trustedAsset("https://$cdn/releases/123?x=y").host).isEqualTo(cdn)
        listOf("http://$cdn", "https://$cdn.invalid", "https://$cdn:4444", "https://host@$cdn", "/unknown").forEach {
            assertThrows(IllegalArgumentException::class.java) { trustedAsset(it) }
        }
    }

    @Test
    fun installerRequiresNewerReleaseSamePackageSdkAndSigner() {
        assertThat(compatible(current, candidate, release, 34)).isTrue()
        listOf(
            candidate.copy(code = current.code),
            candidate.copy(code = current.code - 1),
            candidate.copy(name = "unrelated"),
            candidate.copy(version = "1.9.9"),
            candidate.copy(minimumSdk = 35),
            candidate.copy(signers = emptySet()),
            candidate.copy(signers = setOf("other")),
        ).forEach { assertThat(compatible(current, it, release, 34)).isFalse() }
        assertThat(compatible(current.copy(name = "$PACKAGE.debug"), candidate, release, 34)).isFalse()
    }

    @Test
    fun byteLimitAndDigestMustBothMatch() {
        val sink = ByteArrayOutputStream()
        runBlocking { verifyStream(payload.inputStream(), sink, release, Long.MAX_VALUE) }
        assertThat(sink.toByteArray()).isEqualTo(payload)
        listOf(payload.copyOf(5), payload + 0.toByte(), ByteArray(payload.size)).forEach {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { verifyStream(it.inputStream(), sink, release, Long.MAX_VALUE) }
            }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { verifyStream(payload.inputStream(), sink, release, Long.MIN_VALUE) }
        }
    }

    @Test
    fun skipAffectsOnlyThatVersionAndExplicitRecheckRestoresIt() {
        val skipped = UpdateState(skipped = release.version)
        assertThat(skipped.checked(release, manual = false).visible).isNull()
        assertThat(skipped.checked(release, manual = true).visible).isEqualTo(release)
        val newer = release.copy(version = "2.0.1")
        assertThat(skipped.checked(newer, manual = false).visible).isEqualTo(newer)
    }
}
