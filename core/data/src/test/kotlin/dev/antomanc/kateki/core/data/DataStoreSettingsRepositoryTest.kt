package dev.antomanc.kateki.core.data

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.ThemePreference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreSettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `starts from the spec defaults`() =
        runTest {
            val repo = DataStoreSettingsRepository.create(folder.root.resolve("a.preferences_pb"))

            assertThat(repo.settings.first()).isEqualTo(DataStoreSettingsRepository.DEFAULTS)
        }

    @Test
    fun `an update is written and read back`() =
        runTest {
            val repo = DataStoreSettingsRepository.create(folder.root.resolve("b.preferences_pb"))

            repo.update { it.copy(theme = ThemePreference.SUMI, diet = it.diet.copy(DietaryProfile.VEGAN, "olio EVO")) }
            repo.update { it.copy(targets = it.targets.copy(kcal = 2100), knowsItemGestures = true, healthConnect = true) }

            val settings = repo.settings.first()
            assertThat(settings.theme).isEqualTo(ThemePreference.SUMI)
            assertThat(settings.diet.profile).isEqualTo(DietaryProfile.VEGAN)
            assertThat(settings.diet.notes).isEqualTo("olio EVO")
            assertThat(settings.targets.kcal).isEqualTo(2100)
            assertThat(settings.targets.protein).isEqualTo(DataStoreSettingsRepository.DEFAULTS.targets.protein)
            assertThat(settings.knowsItemGestures).isTrue()
            assertThat(settings.healthConnect).isTrue()
        }

    @Test
    fun `the AI provider is saved and can be cleared`() =
        runTest {
            val repo = DataStoreSettingsRepository.create(folder.root.resolve("c.preferences_pb"))
            val config = AiConfig(AiProvider.CUSTOM, "llama", "http://10.0.0.2:8080/v1")

            repo.update { it.copy(ai = config) }
            assertThat(repo.settings.first().ai).isEqualTo(config)

            repo.update { it.copy(ai = null) }
            assertThat(repo.settings.first().ai).isNull()
        }
}
