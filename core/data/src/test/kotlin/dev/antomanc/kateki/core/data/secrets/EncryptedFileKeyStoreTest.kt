package dev.antomanc.kateki.core.data.secrets

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.AiProvider
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.AEADBadTagException

class EncryptedFileKeyStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Reversible stand-in for the Keystore cipher; fails like a wiped key when told to. */
    private class XorCipher : SecretCipher {
        var broken = false

        override fun encrypt(plain: ByteArray) = plain.map { (it.toInt() xor MASK).toByte() }.toByteArray()

        override fun decrypt(sealed: ByteArray): ByteArray {
            if (broken) throw AEADBadTagException()
            return encrypt(sealed)
        }

        companion object {
            const val MASK = 0x5A
        }
    }

    @Test
    fun `keys are stored encrypted, one per provider, and survive a restart`() =
        runTest {
            val cipher = XorCipher()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val store = EncryptedFileKeyStore(folder.root, cipher, dispatcher)

            store.write(AiProvider.ANTHROPIC, "  sk-ant-secret ")
            store.write(AiProvider.GEMINI, "g-key")

            assertThat(store.read(AiProvider.ANTHROPIC)).isEqualTo("sk-ant-secret")
            assertThat(
                folder.root
                    .resolve("anthropic.key")
                    .readBytes()
                    .decodeToString(),
            ).doesNotContain("secret")
            val reopened = EncryptedFileKeyStore(folder.root, cipher, dispatcher)
            assertThat(reopened.providersWithKey.value).containsExactly(AiProvider.ANTHROPIC, AiProvider.GEMINI)
            assertThat(reopened.read(AiProvider.GEMINI)).isEqualTo("g-key")
        }

    @Test
    fun `a blank key forgets the provider, and an undecryptable file reads as no key`() =
        runTest {
            val cipher = XorCipher()
            val store = EncryptedFileKeyStore(folder.root, cipher, StandardTestDispatcher(testScheduler))
            store.write(AiProvider.OPENAI, "k")

            store.write(AiProvider.OPENAI, " ")
            assertThat(store.providersWithKey.value).isEmpty()
            assertThat(store.read(AiProvider.OPENAI)).isNull()

            store.write(AiProvider.OPENROUTER, "k")
            cipher.broken = true
            assertThat(store.read(AiProvider.OPENROUTER)).isNull()
        }

    @Test
    fun `a key that no longer decrypts is deleted, so settings ask for it again`() =
        runTest {
            val cipher = XorCipher()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val store = EncryptedFileKeyStore(folder.root, cipher, dispatcher)
            store.write(AiProvider.ANTHROPIC, "sk-ant")
            store.write(AiProvider.GEMINI, "g-key")

            cipher.broken = true
            assertThat(store.read(AiProvider.ANTHROPIC)).isNull()

            assertThat(store.providersWithKey.value).containsExactly(AiProvider.GEMINI)
            assertThat(folder.root.resolve("anthropic.key").exists()).isFalse()
            assertThat(EncryptedFileKeyStore(folder.root, cipher, dispatcher).providersWithKey.value).containsExactly(AiProvider.GEMINI)
        }
}
