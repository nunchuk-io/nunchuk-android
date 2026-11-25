package com.nunchuk.android.signer.satochip.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SatochipSeedQuizTest {
    private val words = listOf(
        "legal", "winner", "thank", "year", "wave", "sausage", "worth", "useful", "legal", "winner", "thank", "yellow",
    )

    @Test
    fun `three distinct positions in order, each with three different words including the right one`() {
        repeat(200) { seed ->
            val questions = SatochipSeedQuiz.create(words, Random(seed))

            assertEquals(3, questions.size)
            assertEquals(questions.map { it.position }.sorted(), questions.map { it.position })
            assertEquals(3, questions.map { it.position }.toSet().size)
            questions.forEach { q ->
                assertTrue(q.position in 1..words.size)
                assertEquals(words[q.position - 1], q.answer)
                assertEquals(3, q.options.size)
                assertEquals(3, q.options.toSet().size)
                assertTrue(q.answer in q.options)
                assertTrue(q.options.all { it in words })
            }
        }
    }

    @Test
    fun `positions cover the whole seed, including the last word, for 24 words`() {
        val long = (1..24).map { "w$it" }
        val seen = (0 until 500).flatMap { SatochipSeedQuiz.create(long, Random(it)).map { q -> q.position } }.toSet()
        assertEquals((1..24).toSet(), seen)
    }

    @Test
    fun `only all right answers pass`() {
        val questions = SatochipSeedQuiz.create(words, Random(1))
        val right = questions.associate { it.position to it.answer }

        assertTrue(SatochipSeedQuiz.isCorrect(questions, right))
        assertFalse(SatochipSeedQuiz.isCorrect(questions, right - questions.first().position))
        val q = questions.last()
        assertFalse(SatochipSeedQuiz.isCorrect(questions, right + (q.position to q.options.first { it != q.answer })))
        assertFalse(SatochipSeedQuiz.isCorrect(emptyList(), emptyMap()))
    }

    @Test
    fun `seed phrases are trimmed, lower-cased and single-spaced`() {
        assertEquals("abandon ability able", normalizeSeedPhrase("  Abandon\n ABILITY\t able  "))
        assertEquals("", normalizeSeedPhrase("   "))
    }
}
