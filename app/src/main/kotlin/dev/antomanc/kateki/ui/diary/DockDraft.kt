package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.ShareLaunch
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * The dock's draft before it is sent: words typed or dictated ([ComposerState]), the photo
 * attached to them, and what another app shared into them. A photo the draft lets go of (replaced,
 * removed, or copied in for a share that a newer one overtook) is deleted.
 */
internal class DockDraft(
    private val transient: MutableStateFlow<Transient>,
    private val services: DayServices,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
) {
    private var dictationJob: Job? = null

    /** The last picture shared in; an earlier one still being copied is dropped when it lands. */
    private var latestShare = 0L

    /** Starts dictating after what was typed, or stops the dictation running. */
    fun dictate() = dictateInto(transient.value.draft.trim()) { ui, text -> ui.copy(draft = text) }

    /**
     * Starts dictating into a field, or stops the dictation running: the spoken words go after
     * [typed], and [write] puts the result where it belongs (the dock, or the planner's field).
     */
    fun dictateInto(
        typed: String,
        write: (Transient, String) -> Transient,
    ) {
        if (transient.value.composer is ComposerState.Dictating) {
            services.dictation.stop()
            return
        }
        transient.update { it.copy(composer = ComposerState.Dictating(baseText = typed)) }
        dictationJob =
            scope.launch {
                try {
                    services.dictation.listen().collect { event ->
                        when (event) {
                            is DictationEvent.Partial -> transient.update { write(it, joinWords(typed, event.text)) }
                            is DictationEvent.Final -> transient.update { write(it, joinWords(typed, event.text)) }
                            is DictationEvent.Failed -> toaster.show(AppMessage.DictationFailed(event.problem), null, null)
                        }
                    }
                } finally {
                    transient.update { it.copy(composer = ComposerState.Idle) }
                }
            }
    }

    fun stopDictation() {
        dictationJob?.cancel()
    }

    /** The camera's photo joins the draft, replacing an unsent one, and the camera closes. */
    fun photoTaken(uri: String) {
        val replaced = transient.value.draftPhoto
        transient.update { ui ->
            val nextOverlay =
                when (val open = ui.overlay) {
                    is DayOverlay.Camera -> (open.target as? CameraTarget.QuickAdd)?.quickAdd ?: DayOverlay.None()
                    else -> open
                }
            ui.copy(draftPhoto = uri, overlay = nextOverlay)
        }
        replaced?.let(::delete)
    }

    fun removePhoto() {
        val photo = transient.value.draftPhoto ?: return
        transient.update { it.copy(draftPhoto = null) }
        delete(photo)
    }

    /**
     * Copies a shared picture ([imageUri]) in, in this scope (the ViewModel's, which outlives a
     * rotation), then hands it to [arrive] with [text]; null when it could not be copied. When
     * shares overlap, the last one wins: an earlier copy that lands after it is deleted and never
     * reaches [arrive], so it cannot replace the newer photo.
     */
    fun importShared(
        text: String?,
        imageUri: String,
        arrive: (text: String?, photo: String?) -> Unit,
    ) {
        val share = ++latestShare
        scope.launch {
            val photo =
                try {
                    services.sharedPhotos.import(imageUri)
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            if (share != latestShare) {
                photo?.let { services.photos.delete(it) }
                return@launch
            }
            arrive(text, photo)
        }
    }

    /**
     * Shared [text] goes after what was typed, and a shared [photo] replaces an unsent one. Only
     * the incoming words are capped: what the user typed is never cut.
     */
    fun putShared(
        text: String?,
        photo: String?,
    ) {
        val replaced = transient.value.draftPhoto?.takeIf { photo != null && it != photo }
        transient.update { ui ->
            ui.copy(
                draft = text?.let { joinWords(ui.draft.trim(), it.take(ShareLaunch.MAX_TEXT)) } ?: ui.draft,
                draftPhoto = photo ?: ui.draftPhoto,
                quickLog = QuickLog.WRITE,
            )
        }
        replaced?.let(::delete)
    }

    private fun delete(photo: String) {
        scope.launch { services.photos.delete(photo) }
    }

    private companion object {
        fun joinWords(
            typed: String,
            spoken: String,
        ): String = listOf(typed, spoken.trim()).filter { it.isNotEmpty() }.joinToString(" ")
    }
}
