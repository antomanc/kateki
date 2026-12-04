package dev.antomanc.kateki.core.data.nutrition

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FtsQueryTest {
    @Test
    fun `words become quoted prefix terms without filler`() {
        val terms = FtsQuery.terms("Pasta al pesto, con l'olio EVO!")

        assertThat(terms).containsExactly("pasta", "pesto", "olio", "evo").inOrder()
        assertThat(FtsQuery.all(terms)).isEqualTo(""""pasta"* AND "pesto"* AND "olio"* AND "evo"*""")
        assertThat(FtsQuery.any(listOf("ceci", "lessati"))).isEqualTo(""""ceci"* OR "lessati"*""")
    }

    @Test
    fun `quotes and operators in user text are not passed through`() {
        assertThat(FtsQuery.terms("\"tofu\" OR NEAR(x*")).containsExactly("tofu", "near").inOrder()
    }
}
