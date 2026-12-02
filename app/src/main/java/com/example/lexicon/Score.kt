package com.example.lexicon

import kotlin.math.log2
import kotlin.math.roundToInt

/**
 * The ranked score of a race, higher is better. Every constant of the formula is here:
 * change [VERSION] whenever one of them changes, so older results can be told apart.
 *
 *     speed   = cards / seconds
 *     W_words = 1 + WORDS_WEIGHT × log2(min(N, WORDS_CAP) / WORDS_BASE)
 *     W_level = 1 + LEVEL_WEIGHT × min(L, LEVEL_CAP)
 *     score   = round(SCALE × speed × W_words × W_level)
 *
 * cards counts first-time matches only, so a mistake (and its retry) only ever costs time.
 * N is the number of distinct cards matched, L their average unit level (1 for the first unit of a language).
 */
object Scoring {
    const val VERSION = 1
    const val SCALE = 1000.0
    const val WORDS_BASE = 10.0
    const val WORDS_CAP = 80
    const val WORDS_WEIGHT = 0.1
    const val LEVEL_CAP = 15.0
    const val LEVEL_WEIGHT = 0.02

    /** A race is ranked only with at least this many distinct words. */
    const val MIN_WORDS = 18

    /** [totalMs] is used as the results screen shows it: cut to tenths of a second. */
    fun score(cards: Int, totalMs: Long, words: Int, level: Double): Int {
        val seconds = (totalMs / 100 * 100) / 1000.0
        if (cards <= 0 || words <= 0 || seconds <= 0) return 0
        val speed = cards / seconds
        val wWords = 1 + WORDS_WEIGHT * log2(minOf(words, WORDS_CAP) / WORDS_BASE)
        val wLevel = 1 + LEVEL_WEIGHT * minOf(level, LEVEL_CAP)
        return (SCALE * speed * wWords * wLevel).roundToInt().coerceAtLeast(0)
    }
}

/** The numbers of one race, kept on the phone for every race and, for ranked races, in the player's leaderboard entry. */
data class RaceStats(
    /** Epoch milliseconds. */
    val date: Long,
    /** The language's folder name, which is also its leaderboard. */
    val language: String,
    val units: List<String>,
    val reverse: Boolean,
    val pairs: Int,
    val rounds: Int,
    val totalMs: Long,
    val roundsMs: List<Long>,
    val retryMs: Long,
    /** First-time matches: the cards dealt, without retries of mistaken cards. */
    val cards: Int,
    /** Every right match, retries included. */
    val matches: Int,
    /** Distinct cards matched. */
    val words: Int,
    /** The average unit position (1, 2, …) of the distinct cards. */
    val level: Double,
    val mistakes: Int,
    val score: Int,
    val formula: Int = Scoring.VERSION,
    val app: String = "",
    /** Kept on the phone only: whether the race was played as a ranked race. */
    val ranked: Boolean = false,
) {
    val eligible get() = words >= Scoring.MIN_WORDS

    /** Percent of matches that were right. */
    val accuracy get() = if (matches + mistakes == 0) 100 else (100.0 * matches / (matches + mistakes)).roundToInt()

    val msPerCard get() = if (cards == 0) 0L else totalMs / cards

    /** The numbers as stored, without [ranked]: Firestore takes this map as it is, and the history file as JSON. */
    fun toMap(): Map<String, Any> = mapOf(
        "date" to date,
        "language" to language,
        "units" to units,
        "reverse" to reverse,
        "pairs" to pairs,
        "rounds" to rounds,
        "totalMs" to totalMs,
        "roundsMs" to roundsMs,
        "retryMs" to retryMs,
        "cards" to cards,
        "matches" to matches,
        "words" to words,
        "level" to level,
        "mistakes" to mistakes,
        "accuracy" to accuracy,
        "msPerCard" to msPerCard,
        "score" to score,
        "formula" to formula,
        "app" to app,
    )

    companion object {
        /** Reads [toMap]'s numbers back, from Firestore or JSON; null when one is missing. */
        fun fromMap(map: Map<String, Any?>): RaceStats? = runCatching {
            fun num(key: String) = map[key] as Number
            RaceStats(
                date = num("date").toLong(),
                language = map["language"] as String,
                units = (map["units"] as List<*>).map { it.toString() },
                reverse = map["reverse"] as Boolean,
                pairs = num("pairs").toInt(),
                rounds = num("rounds").toInt(),
                totalMs = num("totalMs").toLong(),
                roundsMs = (map["roundsMs"] as List<*>).map { (it as Number).toLong() },
                retryMs = num("retryMs").toLong(),
                cards = num("cards").toInt(),
                matches = num("matches").toInt(),
                words = num("words").toInt(),
                level = num("level").toDouble(),
                mistakes = num("mistakes").toInt(),
                score = num("score").toInt(),
                formula = num("formula").toInt(),
                app = map["app"]?.toString().orEmpty(),
                ranked = map["ranked"] == true,
            )
        }.getOrNull()
    }
}

/** The stats of a finished [race] in [lang], with its timings as the results screen shows them. */
fun raceStats(
    lang: Language,
    options: RaceOptions,
    race: Race,
    totalMs: Long,
    roundsMs: List<Long>,
    retryMs: Long,
    date: Long,
    app: String,
    ranked: Boolean,
): RaceStats {
    val levels = lang.units.withIndex()
        .flatMap { (i, unit) -> (unit.cards + unit.senseCards).map { it.entry to i + 1 } }
        .toMap()
    val distinct = race.solved.distinctBy { it.id }
    val level = distinct.map { levels[it.entry] ?: 1 }.average().takeIf { !it.isNaN() } ?: 1.0
    // Retries come after every card is dealt, so the first-time matches are the cards dealt.
    val cards = minOf(race.matched, race.regular)
    return RaceStats(
        date = date,
        language = lang.folder,
        units = lang.activeUnits(options).map { it.id },
        reverse = options.reverse,
        pairs = options.pairs,
        rounds = options.rounds,
        totalMs = totalMs,
        roundsMs = roundsMs,
        retryMs = retryMs,
        cards = cards,
        matches = race.matched,
        words = distinct.size,
        level = level,
        mistakes = race.mistakes,
        score = Scoring.score(cards, totalMs, distinct.size, level),
        app = app,
        ranked = ranked,
    )
}
