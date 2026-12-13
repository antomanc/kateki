package dev.antomanc.kateki.ui.settings

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.AiSetup
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.secrets.InMemoryApiKeyStore
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiSettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val settings =
        InMemorySettingsRepository(UserSettings(ThemePreference.SYSTEM, DietPreferences(DietaryProfile.OMNIVORE)))
    private val keys = InMemoryApiKeyStore()
    private val asked = mutableListOf<AiSetup>()
    private val validKey = "sk-valid"
    private lateinit var viewModel: AiSettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel =
            AiSettingsViewModel(settings, keys) { setup ->
                asked += setup
                ModelLister(setup.apiKey == validKey)
            }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.subscribe() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
    }

    private val state get() = viewModel.state.value

    @Test
    fun `the state says when the saved settings have been read`() =
        runTest(dispatcher) {
            assertThat(state.isLoaded).isFalse()
            subscribe()
            advanceUntilIdle()
            assertThat(state.isLoaded).isTrue()
        }

    @Test
    fun `choosing a provider suggests its model and a saved key is checked`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onProviderSelect(AiProvider.ANTHROPIC)
            advanceUntilIdle()
            assertThat(state.provider).isEqualTo(AiProvider.ANTHROPIC)
            assertThat(state.model).isEqualTo("claude-opus-5-5")
            assertThat(state.hasKey).isFalse()
            assertThat(asked).isEmpty()

            viewModel.onApiKeySave(" $validKey ")
            advanceUntilIdle()

            assertThat(state.hasKey).isTrue()
            assertThat(state.check).isEqualTo(KeyCheck.Valid(MODELS))
            assertThat(asked.single().apiKey).isEqualTo(validKey)
        }

    @Test
    fun `Gemini suggests Hydrogen without forcing a fast model or calling the provider`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onProviderSelect(AiProvider.GEMINI)
            advanceUntilIdle()

            assertThat(state.model).isEqualTo("gemini-4-hydrogen")
            assertThat(state.fastModel).isEmpty()
            assertThat(state.hasKey).isFalse()
            assertThat(asked).isEmpty()
        }

    @Test
    fun `a rejected key says so and can be removed`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onProviderSelect(AiProvider.GEMINI)
            viewModel.onApiKeySave("wrong")
            advanceUntilIdle()
            assertThat(state.check).isEqualTo(KeyCheck.Failed(EstimationErrorReason.AUTH))

            viewModel.onApiKeyClear()
            advanceUntilIdle()

            assertThat(state.hasKey).isFalse()
            assertThat(state.check).isEqualTo(KeyCheck.Idle)
        }

    @Test
    fun `switching provider keeps each key and checks the one already saved`() =
        runTest(dispatcher) {
            subscribe()
            keys.write(AiProvider.OPENAI, validKey)
            viewModel.onProviderSelect(AiProvider.ANTHROPIC)
            advanceUntilIdle()
            assertThat(state.check).isEqualTo(KeyCheck.Idle)

            viewModel.onProviderSelect(AiProvider.OPENAI)
            advanceUntilIdle()

            assertThat(state.hasKey).isTrue()
            assertThat(state.model).isEqualTo("gpt-6-luna")
            assertThat(state.check).isEqualTo(KeyCheck.Valid(MODELS))
        }

    @Test
    fun `a custom model cannot be used or checked until its server address is valid`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onProviderSelect(AiProvider.CUSTOM)
            viewModel.onModelChange("local")
            advanceUntilIdle()
            for (bad in listOf("", "missing-scheme/v1", "http://host:99999/v1", "https://host/v1?x=1")) {
                viewModel.onBaseUrlChange(bad)
                advanceUntilIdle()
                viewModel.onCheck()
                advanceUntilIdle()
                assertThat(state.isConfigured).isFalse()
                assertThat(asked).isEmpty()
            }
            viewModel.onBaseUrlChange("http://localhost:8080/v1")
            advanceUntilIdle()
            assertThat(state.isConfigured).isTrue()
        }

    @Test
    fun `catalogue timeout is independent of the longer meal timeout`() =
        runTest(dispatcher) {
            viewModel =
                AiSettingsViewModel(settings, keys) {
                    object : LlmClient {
                        override suspend fun complete(request: LlmRequest): LlmTurn = error("No inference during a check")

                        override suspend fun models(): List<String> = kotlinx.coroutines.awaitCancellation()
                    }
                }
            subscribe()
            viewModel.onProviderSelect(AiProvider.GEMINI)
            viewModel.onApiKeySave(validKey)
            advanceUntilIdle()
            assertThat(state.check).isEqualTo(KeyCheck.Failed(EstimationErrorReason.TIMEOUT))
        }

    @Test
    fun `fast model persists trimmed and clears when blank`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onProviderSelect(AiProvider.ANTHROPIC)
            viewModel.onFastModelChange(" claude-haiku-5-5 ")
            advanceUntilIdle()

            assertThat(state.fastModel).isEqualTo("claude-haiku-5-5")

            viewModel.onFastModelChange("   ")
            advanceUntilIdle()
            assertThat(state.fastModel).isEmpty()
        }

    private class ModelLister(
        private val accepts: Boolean,
    ) : LlmClient {
        override suspend fun complete(request: LlmRequest): LlmTurn = error("Settings never estimate")

        override suspend fun models(): List<String> =
            if (accepts) {
                MODELS
            } else {
                throw LlmException(
                    LlmException.Kind.AUTH,
                    "invalid x-api-key",
                )
            }
    }

    private companion object {
        val MODELS = persistentListOf("claude-opus-5-5", "claude-sonnet-5-5")
    }
}
