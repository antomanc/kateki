package dev.antomanc.kateki.updates

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
internal class UpdateCenterTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val release = StableRelease("12.0.0", 10_000_000L, "a".repeat(64))

    private fun metadata(): JSONObject {
        val asset =
            JSONObject()
                .put("name", "kateki-12.0.0.apk")
                .put("browser_download_url", release.url)
                .put("digest", "sha256:${release.sha256}")
                .put("state", "uploaded")
                .put("size", release.bytes)
        return JSONObject()
            .put("tag_name", "v12.0.0")
            .put("prerelease", false)
            .put("draft", false)
            .put("assets", JSONArray().put(asset).put(JSONObject().put("name", "SHA256SUMS")))
    }

    @Test(timeout = 15_000)
    fun parseOnlyCompleteStableReleases() {
        assertThat(parseLatest(metadata(), "1.0.0")).isEqualTo(release)
        assertThat(parseLatest(metadata(), "12.0.0")).isNull()
        val invalid =
            listOf(
                metadata().put("draft", true),
                metadata().put("prerelease", true),
                metadata().put("tag_name", "v12.0.0-beta"),
                metadata().put("tag_name", "v0.1.2"),
                metadata().put("assets", JSONArray()),
            )
        invalid.forEach { assertThrows(RuntimeException::class.java) { parseLatest(it, "1.0.0") } }
    }

    @Test(timeout = 15_000)
    fun rejectWrongOriginsDuplicateAssetsMissingDigestsAndOversizedApks() {
        val bad =
            listOf(
                "name" to "alternate.apk",
                "browser_download_url" to "https://example.org/file",
                "digest" to "sha256:00",
                "state" to "pending",
                "size" to MAX_APK + 1,
                "size" to 0,
            )
        bad.forEach { (key, value) ->
            val json = metadata()
            json.getJSONArray("assets").getJSONObject(0).put(key, value)
            assertThrows(RuntimeException::class.java) { parseLatest(json, "1.0.0") }
        }
        val duplicate = metadata()
        val assets = duplicate.getJSONArray("assets")
        assets.put(assets.getJSONObject(0))
        assertThrows(RuntimeException::class.java) { parseLatest(duplicate, "1.0.0") }
    }

    @Test(timeout = 15_000)
    fun optInSurvivesProcessRestartSkipAndDisable() =
        runBlocking {
            var requests = 0
            val scheduling = mutableListOf<Boolean>()

            fun center() =
                UpdateCenter(context, {
                    requests++
                    release
                }, { scheduling += it }, true)
            val first = center()
            first.start()
            first.checkForUpdates(manual = false)
            assertThat(requests).isEqualTo(0)
            assertThat(scheduling).isEmpty()
            first.daily(true)
            first.checkForUpdates(manual = false)
            assertThat(first.state.value.visible).isEqualTo(release)
            first.skip()
            val next = center()
            next.start()
            assertThat(next.state.value.visible).isNull()
            next.checkForUpdates(manual = false)
            assertThat(next.state.value.visible).isNull()
            next.daily(false)
            next.checkForUpdates(manual = false)
            assertThat(requests).isEqualTo(2)
            assertThat(scheduling).containsExactly(true, true, false).inOrder()
            next.checkForUpdates(manual = true)
            assertThat(next.state.value.visible).isEqualTo(release)
            assertThat(next.state.value.automatic).isFalse()
        }

    @Test(timeout = 15_000)
    fun nonGithubBuildsNeverScheduleOrRequest() =
        runBlocking {
            var touched = false
            val center =
                UpdateCenter(context, {
                    touched = true
                    release
                }, { touched = true }, false)
            center.daily(true)
            center.start()
            center.checkForUpdates(manual = true)
            center.checkForUpdates(manual = false)
            assertThat(touched).isFalse()
        }

    @Test(timeout = 15_000)
    fun offlineAndMalformedResultsDoNotClaimCurrent() =
        runBlocking {
            val center = UpdateCenter(context, { throw IOException() }, {}, true)
            assertThat(center.checkForUpdates(manual = true)).isFalse()
            assertThat(center.state.value.phase).isEqualTo(UpdatePhase.OFFLINE)
            val invalid = UpdateCenter(context, { parseLatest(JSONObject(), "1.0.0") }, {}, true)
            assertThat(invalid.checkForUpdates(manual = true)).isFalse()
            assertThat(invalid.state.value.phase).isEqualTo(UpdatePhase.INVALID)
        }

    @Test(timeout = 15_000)
    fun cancellationPropagatesAndClearsBusyState() {
        val center = UpdateCenter(context, { throw CancellationException() }, {}, true)
        assertThrows(CancellationException::class.java) { runBlocking { center.checkForUpdates(manual = true) } }
        assertThat(center.state.value.busy).isFalse()
    }

    @Test(timeout = 15_000)
    fun onlyAUserTransferCanReachReadyAndInstallationRechecksTheArchive() =
        runBlocking {
            val small = release.copy(bytes = 3)
            var downloads = 0
            var checks = 0
            val center =
                UpdateCenter(
                    context,
                    fetch = { small },
                    schedule = {},
                    enabled = true,
                    transfer = { _, file ->
                        downloads++
                        file.writeBytes(byteArrayOf(1, 2, 3))
                    },
                    verify = { _, _ -> checks++ },
                )
            center.daily(true)
            center.checkForUpdates(manual = false)
            assertThat(downloads).isEqualTo(0)
            center.download()
            assertThat(downloads).isEqualTo(1)
            assertThat(checks).isEqualTo(1)
            assertThat(center.state.value.phase).isEqualTo(UpdatePhase.READY)
            val apk = requireNotNull(center.verifiedFile())
            assertThat(checks).isEqualTo(2)
            center.skip()
            assertThat(apk.exists()).isFalse()
            assertThat(center.verifiedFile()).isNull()
        }

    @Test(timeout = 15_000)
    fun failedValidationRemovesTemporaryFileAndNeverReachesInstaller() =
        runBlocking {
            val center =
                UpdateCenter(
                    context,
                    fetch = { release },
                    schedule = {},
                    enabled = true,
                    transfer = { _, file -> file.writeText("test fixture") },
                    verify = { _, _ -> throw IllegalArgumentException() },
                )
            center.checkForUpdates(manual = true)
            assertThat(center.download()).isFalse()
            assertThat(center.state.value.phase).isEqualTo(UpdatePhase.INVALID)
            assertThat(center.verifiedFile()).isNull()
            assertThat(context.cacheDir.resolve("kateki-update.part.apk").exists()).isFalse()
        }
}
