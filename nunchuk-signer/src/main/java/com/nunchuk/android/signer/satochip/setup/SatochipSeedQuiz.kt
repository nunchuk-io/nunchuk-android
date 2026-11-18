package com.nunchuk.android.signer.satochip.setup

import kotlin.random.Random

/** One "Word #N" row of the backup check: the word at [position] (1-based) is [answer], one of [options]. */
data class SeedWordQuestion(
    val position: Int,
    val options: List<String>,
    val answer: String,
)

/**
 * Backup check of a generated seed: [QUESTIONS] random positions, each with [OPTIONS] candidate
 * words taken from the seed itself (the right one plus other words of the seed), so a guess from
 * the list alone does not pass. Never log the words.
 */
internal object SatochipSeedQuiz {
    const val QUESTIONS = 3
    const val OPTIONS = 3

    fun create(words: List<String>, random: Random = Random.Default): List<SeedWordQuestion> {
        require(words.size >= QUESTIONS) { "Seed too short" }
        val positions = words.indices.shuffled(random).take(QUESTIONS).sorted()
        val distinct = words.distinct()
        return positions.map { index ->
            val answer = words[index]
            val others = distinct.filter { it != answer }.shuffled(random).take(OPTIONS - 1)
            SeedWordQuestion(
                position = index + 1,
                options = (others + answer).shuffled(random),
                answer = answer,
            )
        }
    }

    /** True when every question has its right word in [selections] (position → chosen word). */
    fun isCorrect(questions: List<SeedWordQuestion>, selections: Map<Int, String>): Boolean =
        questions.isNotEmpty() && questions.all { selections[it.position] == it.answer }
}

/** Lower case, single spaces: how the seed is checked and imported. */
internal fun normalizeSeedPhrase(input: String): String =
    input.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
