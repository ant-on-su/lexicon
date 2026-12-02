package com.example.lexicon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ScoreTest {
    @Test
    fun scoreFollowsTheFormula() {
        // speed 0.5, W_words 1 + 0.1 × log2(1.8), W_level 1.02
        assertEquals(553, Scoring.score(cards = 18, totalMs = 36_000, words = 18, level = 1.0))
    }

    @Test
    fun timeIsCutToTenthsAsShown() {
        assertEquals(Scoring.score(18, 36_000, 18, 1.0), Scoring.score(18, 36_099, 18, 1.0))
    }

    @Test
    fun wordsAndLevelAreCapped() {
        assertEquals(Scoring.score(100, 200_000, 80, 15.0), Scoring.score(100, 200_000, 300, 40.0))
    }

    @Test
    fun moreWordsAndHigherLevelsScoreMore() {
        val base = Scoring.score(40, 80_000, 18, 1.0)
        assertTrue(Scoring.score(40, 80_000, 40, 1.0) > base)
        assertTrue(Scoring.score(40, 80_000, 18, 5.0) > base)
    }

    private fun unit(id: String, n: Int) = WordUnit(
        id, id, null, null,
        cards = List(n) { Card("$id/w$it/0", "$id/w$it", "$id term $it", "$id vertaling $it") },
    )

    private fun play(race: Race, missFirst: Boolean) {
        var missed = !missFirst
        while (!race.finished) {
            val card = race.left.filterNotNull().first()
            if (!missed) {
                race.miss(card)
                missed = true
            }
            race.solve(card)
        }
    }

    @Test
    fun retriesDoNotCountAsCards() {
        val lang = Language("latin", "Latin", "Dutch", listOf(unit("u1", 15), unit("u2", 15)))
        val options = RaceOptions()
        val race = Race(lang.cards(options), pairs = 6, total = 18, random = Random(1))
        play(race, missFirst = true)
        val stats = raceStats(lang, options, race, 40_000, listOf(13_000, 13_000, 14_000), 0, 0, "test", true)
        assertEquals(19, stats.matches)
        assertEquals(18, stats.cards)
        assertEquals(18, stats.words)
        assertEquals(1, stats.mistakes)
        assertEquals(95, stats.accuracy)
        assertTrue(stats.eligible)
        assertTrue(stats.level in 1.0..2.0)
        assertEquals(Scoring.score(18, 40_000, 18, stats.level), stats.score)
    }

    @Test
    fun fewWordsAreNotRanked() {
        val lang = Language("latin", "Latin", "Dutch", listOf(unit("u1", 10)))
        val options = RaceOptions()
        val race = Race(lang.cards(options), pairs = 6, total = 18, random = Random(2))
        play(race, missFirst = false)
        val stats = raceStats(lang, options, race, 30_000, emptyList(), 0, 0, "test", true)
        assertEquals(10, stats.words)
        assertFalse(stats.eligible)
    }

    @Test
    fun statsSurviveTheirMap() {
        val stats = RaceStats(1L, "latin", listOf("a", "b"), true, 6, 3, 40_000, listOf(1, 2, 3), 500, 18, 19, 18, 2.5, 1, 600, ranked = true)
        assertEquals(stats.copy(ranked = false), RaceStats.fromMap(stats.toMap()))
        assertEquals(stats, RaceStats.fromMap(stats.toMap() + ("ranked" to true)))
    }
}
