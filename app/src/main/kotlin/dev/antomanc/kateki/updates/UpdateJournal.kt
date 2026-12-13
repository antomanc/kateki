package dev.antomanc.kateki.updates

import android.util.AtomicFile
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** This installation only. No account, food, tracking token, URLs or permission restored from a diary backup. */
internal class UpdateJournal(directory: File) {
    private val file = AtomicFile(File(directory, "github-updates.json"))

    fun read(installed: String): UpdateState =
        try {
            val value = JSONObject(file.readFully().decodeToString())
            val release =
                value.optJSONObject("candidate")?.let {
                    StableRelease(it.getString("version"), it.getLong("bytes"), it.getString("sha256"))
                        .takeIf { candidate -> isUpgrade(candidate.version, installed) }
                }
            UpdateState(
                automatic = value.optBoolean("daily", false),
                offer = release,
                skipped = value.optString("skip", ""),
            )
        } catch (_: IOException) {
            UpdateState()
        } catch (_: JSONException) {
            UpdateState()
        } catch (_: IllegalArgumentException) {
            UpdateState()
        }

    fun write(state: UpdateState) {
        val value = JSONObject().put("daily", state.automatic).put("skip", state.skipped)
        state.offer?.let {
            value.put(
                "candidate",
                JSONObject().put("version", it.version).put("bytes", it.bytes).put("sha256", it.sha256),
            )
        }
        val stream = file.startWrite()
        try {
            stream.write(value.toString().encodeToByteArray())
            file.finishWrite(stream)
        } catch (error: IOException) {
            file.failWrite(stream)
            throw error
        }
    }
}
