package dev.antomanc.kateki.platform

import kotlinx.coroutines.flow.Flow

/** Why dictation stopped without text. */
enum class DictationProblem {
    /** No speech service on the device, or it failed. */
    UNAVAILABLE,

    /** The service needs the network and there is none. */
    OFFLINE,

    /** The service has no model for the app's language. */
    LANGUAGE,

    /** The microphone permission was revoked while listening. */
    NO_PERMISSION,
}

sealed interface DictationEvent {
    /** The words so far; each partial replaces the previous one. */
    data class Partial(
        val text: String,
    ) : DictationEvent

    /** The last words; the flow completes after it. Empty when nothing was understood. */
    data class Final(
        val text: String,
    ) : DictationEvent

    /** The flow completes after it. */
    data class Failed(
        val problem: DictationProblem,
    ) : DictationEvent
}

/** Speech to text, streamed while the user speaks (SPEC §1, voice input). */
interface Dictation {
    /** Listens until the user pauses or calls [stop]; cancelling the flow aborts. */
    fun listen(): Flow<DictationEvent>

    /** Ends the current session early; its last words still arrive as [DictationEvent.Final]. */
    fun stop()
}
