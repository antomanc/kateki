package dev.antomanc.kateki.platform

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

/**
 * Android's [SpeechRecognizer] with whichever recognition service the user chose in system
 * settings, in the app's language, with partial results. Audio stays with that service.
 */
class SpeechDictation(
    private val context: Context,
) : Dictation {
    private var active: SpeechRecognizer? = null

    override fun listen(): Flow<DictationEvent> =
        callbackFlow {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                trySend(DictationEvent.Failed(DictationProblem.UNAVAILABLE))
                close()
                awaitClose()
                return@callbackFlow
            }
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            active = recognizer
            recognizer.setRecognitionListener(
                object : RecognitionListener {
                    private var heard = ""

                    override fun onPartialResults(partialResults: Bundle) {
                        partialResults.best()?.let {
                            heard = it
                            trySend(DictationEvent.Partial(it))
                        }
                    }

                    override fun onResults(results: Bundle) {
                        trySend(DictationEvent.Final(results.best() ?: heard))
                        close()
                    }

                    override fun onError(error: Int) {
                        trySend(eventFor(error, heard))
                        close()
                    }

                    override fun onReadyForSpeech(params: Bundle?) = Unit

                    override fun onBeginningOfSpeech() = Unit

                    override fun onRmsChanged(rmsdB: Float) = Unit

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() = Unit

                    override fun onEvent(
                        eventType: Int,
                        params: Bundle?,
                    ) = Unit
                },
            )
            recognizer.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE,
                        context.resources.configuration.locales[0]
                            .toLanguageTag(),
                    ).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true),
            )
            awaitClose {
                recognizer.destroy()
                if (active === recognizer) active = null
            }
        }.flowOn(Dispatchers.Main.immediate)

    override fun stop() {
        active?.stopListening()
    }

    private fun Bundle.best(): String? = getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    /** Silence or nothing understood is a normal end: keep whatever was heard. */
    private fun eventFor(
        error: Int,
        heard: String,
    ): DictationEvent =
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                DictationEvent.Final(heard)
            }

            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                DictationEvent.Failed(DictationProblem.NO_PERMISSION)
            }

            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            -> {
                DictationEvent.Failed(DictationProblem.OFFLINE)
            }

            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                DictationEvent.Failed(DictationProblem.LANGUAGE)
            }

            else -> {
                DictationEvent.Failed(DictationProblem.UNAVAILABLE)
            }
        }
}
