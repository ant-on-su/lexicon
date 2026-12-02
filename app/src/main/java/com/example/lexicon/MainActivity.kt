package com.example.lexicon

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.lexicon.ui.theme.Cream
import com.example.lexicon.ui.theme.LexiconTheme
import com.example.lexicon.ui.theme.Pastels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var feedback: Feedback
    private lateinit var speech: Speech

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(transparent, transparent),
            navigationBarStyle = SystemBarStyle.light(transparent, transparent),
        )
        val prefs = Prefs(this)
        val ranking = Ranking(applicationContext)
        val history = History(this)
        feedback = Feedback(this)
        speech = Speech(this)
        setContent {
            LexiconTheme {
                Box {
                    LexiconApp(prefs, feedback, speech, ranking, history)
                    Splash()
                }
            }
        }
    }

    override fun onDestroy() {
        feedback.release()
        speech.release()
        super.onDestroy()
    }
}

private sealed interface Screen {
    data object Languages : Screen
    data class Modes(val lang: Language) : Screen
    data class Learning(val lang: Language) : Screen
    data class Checking(val lang: Language) : Screen
    data class Start(val lang: Language) : Screen
    data class Racing(val lang: Language, val options: RaceOptions) : Screen
    data class Results(val lang: Language, val options: RaceOptions, val result: RaceResult) : Screen
    data class Mistakes(val lang: Language) : Screen
    data class TestingMistakes(val lang: Language) : Screen
    data class Leaderboard(val lang: Language, val back: Screen) : Screen
    data class Stats(val lang: Language, val back: Screen) : Screen
}

@Composable
private fun LexiconApp(prefs: Prefs, feedback: Feedback, speech: Speech, ranking: Ranking, history: History) {
    val context = LocalContext.current.applicationContext
    var folder by remember { mutableStateOf(prefs.wordFolder) }
    var feedbackOptions by remember { mutableStateOf(prefs.feedback()) }
    val library by produceState<Library?>(null, folder) {
        value = withContext(Dispatchers.IO) { loadLibrary(context, folder) }
    }
    val languages = library?.languages
    var screen by remember { mutableStateOf<Screen>(Screen.Languages) }
    val colorOf = { lang: Language -> Pastels[(languages?.indexOf(lang) ?: 0).coerceAtLeast(0) % Pastels.size] }
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf(prefs.profile) }
    // The profile sheet is open for this language's colours; it opens by itself once per launch when there is no profile.
    var profileFor by remember { mutableStateOf<Language?>(null) }
    var askedProfile by remember { mutableStateOf(false) }
    val askProfile = { lang: Language ->
        if (profile == null && !askedProfile) {
            askedProfile = true
            profileFor = lang
        }
    }

    /** Puts the best ranked race of [lang] on its leaderboard, when it beats the entry there. Returns the rank, null when unknown. */
    suspend fun sync(lang: String): Int? {
        val player = profile ?: return null
        val best = withContext(Dispatchers.IO) { history.bestRanked(lang, prefs.rankedSince) } ?: return null
        prefs.boards += lang
        return ranking.submit(best, player)?.also { prefs.saveLastRank(lang, it) }
    }

    BackHandler(enabled = screen != Screen.Languages) {
        screen = when (val s = screen) {
            Screen.Languages -> s
            is Screen.Modes -> Screen.Languages
            is Screen.Learning -> Screen.Modes(s.lang)
            is Screen.Checking -> Screen.Modes(s.lang)
            is Screen.Start -> Screen.Modes(s.lang)
            is Screen.Racing -> Screen.Start(s.lang)
            is Screen.Results -> Screen.Start(s.lang)
            is Screen.Mistakes -> Screen.Modes(s.lang)
            is Screen.TestingMistakes -> Screen.Mistakes(s.lang)
            is Screen.Leaderboard -> s.back
            is Screen.Stats -> s.back
        }
    }

    Box(Modifier.fillMaxSize().background(Cream).safeDrawingPadding()) {
        when (val s = screen) {
            Screen.Languages -> LanguageScreen(
                library = library,
                colorOf = colorOf,
                onFolder = { uri ->
                    val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
                    folder?.let { runCatching { context.contentResolver.releasePersistableUriPermission(it, read) } }
                    uri?.let { context.contentResolver.takePersistableUriPermission(it, read) }
                    prefs.wordFolder = uri
                    folder = uri
                },
                feedback = feedback,
                feedbackOptions = feedbackOptions,
                onFeedbackOptions = {
                    feedbackOptions = it
                    prefs.saveFeedback(it)
                },
                onPick = { screen = Screen.Modes(it) },
            )
            is Screen.Modes -> {
                var options by remember(s.lang) { mutableStateOf(prefs.options(s.lang.folder)) }
                val mistakes = remember(s.lang) { prefs.mistakes(s.lang.folder) }
                ModeScreen(
                    lang = s.lang,
                    color = colorOf(s.lang),
                    options = options,
                    onOptions = {
                        options = it
                        prefs.saveOptions(s.lang.folder, it)
                    },
                    mistakes = mistakes,
                    onLearn = {
                        // Check follows Learn: it opens next at the unit Learn ends at.
                        prefs.saveCheckUnit(s.lang.folder, null)
                        screen = Screen.Learning(s.lang)
                    },
                    onCheck = { screen = Screen.Checking(s.lang) },
                    onRace = { screen = Screen.Start(s.lang) },
                    onCorrect = { screen = Screen.Mistakes(s.lang) },
                    onLeaderboard = if (ranking.enabled) ({ screen = Screen.Leaderboard(s.lang, s) }) else null,
                    profile = profile,
                    onProfile = { profileFor = s.lang },
                )
            }
            is Screen.Learning -> LearnScreen(
                lang = s.lang,
                color = colorOf(s.lang),
                speech = speech,
                start = remember(s.lang) { prefs.learnAt(s.lang.folder) },
                onPlace = { unit, entry -> prefs.saveLearnAt(s.lang.folder, unit, entry) },
            )
            is Screen.Checking -> {
                val options = remember(s.lang) { prefs.options(s.lang.folder) }
                val start = remember(s.lang) {
                    val id = prefs.checkUnit(s.lang.folder) ?: prefs.learnAt(s.lang.folder)?.first
                    (s.lang.units.find { it.id == id } ?: s.lang.units.first()).also { prefs.saveCheckUnit(s.lang.folder, it.id) }
                }
                CheckScreen(
                    lang = s.lang,
                    color = colorOf(s.lang),
                    speech = speech,
                    options = options,
                    start = start,
                    onUnit = { prefs.saveCheckUnit(s.lang.folder, it.id) },
                    onCue = { feedback.play(it, feedbackOptions) },
                    onMiss = { if (options.checkMistakes) prefs.addMistake(s.lang.folder, it.id) },
                    onDone = { screen = Screen.Modes(s.lang) },
                )
            }
            is Screen.Start -> {
                var options by remember(s.lang) { mutableStateOf(prefs.options(s.lang.folder)) }
                val extra = remember(s.lang) { s.lang.poorlyLearned(prefs.mistakes(s.lang.folder)) }
                // Cards are dealt least-shown first, so a race has as many distinct words as it deals, up to the pool's size.
                val words = remember(s.lang, options) {
                    val deals = options.pairs * options.rounds + extra.size
                    minOf((s.lang.cards(options) + extra).distinctBy { it.id }.size, deals)
                }
                StartScreen(
                    s.lang,
                    colorOf(s.lang),
                    options,
                    prefs.best(bestKey(s.lang, options)),
                    extra.size,
                    words,
                    onRanked = if (ranking.enabled) { ranked ->
                        options = options.copy(ranked = ranked)
                        prefs.saveOptions(s.lang.folder, options)
                    } else null,
                ) {
                    screen = Screen.Racing(s.lang, options)
                }
            }
            is Screen.Racing -> RaceScreen(
                colorOf(s.lang),
                s.options,
                newRace = {
                    val extra = s.lang.poorlyLearned(prefs.mistakes(s.lang.folder))
                    Race(s.lang.cards(s.options), s.options.pairs, s.options.pairs * s.options.rounds, extra = extra)
                },
                onCue = { feedback.play(it, feedbackOptions) },
                onMiss = { prefs.addMistake(s.lang.folder, it.id) },
            ) { race, totalMs, roundsMs, retryMs ->
                // Poorly learned words matched without a mistake are cleared, as in a correction.
                val cleared = race.extra.filter { it in race.solved && it !in race.missed }.map { it.id }
                if (cleared.isNotEmpty()) prefs.saveMistakes(s.lang.folder, prefs.mistakes(s.lang.folder) - cleared.toSet())
                val key = bestKey(s.lang, s.options)
                val previous = prefs.best(key)
                if (previous == null || totalMs < previous) prefs.saveBest(key, totalMs)
                val newBest = previous != null && totalMs < previous
                val stats = raceStats(
                    s.lang, s.options, race, totalMs, roundsMs, retryMs,
                    date = System.currentTimeMillis(),
                    app = BuildConfig.VERSION_NAME,
                    ranked = s.options.ranked && ranking.enabled,
                )
                val bestScore = if (stats.ranked) history.bestRanked(s.lang.folder, prefs.rankedSince) else null
                history.add(stats)
                val personalBest = stats.ranked && stats.eligible && bestScore != null && stats.score > bestScore.score
                feedback.play(if (newBest || personalBest) Cue.Record else Cue.Finish, feedbackOptions)
                screen = Screen.Results(
                    s.lang,
                    s.options,
                    RaceResult(
                        totalMs = totalMs,
                        mistakes = race.mistakes,
                        roundsMs = roundsMs,
                        retryMs = retryMs,
                        bestMs = minOf(previous ?: totalMs, totalMs),
                        newBest = newBest,
                        stats = stats,
                        personalBest = personalBest,
                    ),
                )
            }
            is Screen.Results -> {
                val stats = s.result.stats
                var ranked by remember(s) { mutableStateOf(Ranked(noProfile = profile == null)) }
                LaunchedEffect(s, profile) {
                    if (!stats.ranked || !stats.eligible) return@LaunchedEffect
                    if (profile == null) {
                        ranked = Ranked(noProfile = true)
                        askProfile(s.lang)
                        return@LaunchedEffect
                    }
                    ranked = Ranked(uploading = true)
                    ranked = Ranked(rank = sync(s.lang.folder))
                }
                ResultsScreen(
                    color = colorOf(s.lang),
                    result = s.result,
                    ranking = ranked.takeIf { stats.ranked },
                    onLeaderboard = { screen = Screen.Leaderboard(s.lang, s) },
                    onAgain = { screen = Screen.Racing(s.lang, s.options) },
                    onMenu = { screen = Screen.Languages },
                )
            }
            is Screen.Leaderboard -> {
                LaunchedEffect(s) { askProfile(s.lang) }
                LeaderboardScreen(
                    lang = s.lang,
                    color = colorOf(s.lang),
                    profile = profile,
                    lastRank = prefs.lastRank(s.lang.folder),
                    load = {
                        sync(s.lang.folder)
                        ranking.board(s.lang.folder).also { board ->
                            if (!board.offline && board.myRank != null) prefs.saveLastRank(s.lang.folder, board.myRank)
                        }
                    },
                    onProfile = { profileFor = s.lang },
                )
            }
            is Screen.Stats -> StatsScreen(
                races = remember(s) { history.all() },
                languages = languages.orEmpty(),
                color = colorOf(s.lang),
            )
            is Screen.Mistakes -> MistakesScreen(
                lang = s.lang,
                color = colorOf(s.lang),
                speech = speech,
                mistaken = remember(s) { s.lang.mistakenWords(prefs.mistakes(s.lang.folder)) },
                onTest = { screen = Screen.TestingMistakes(s.lang) },
            )
            is Screen.TestingMistakes -> {
                val options = remember(s.lang) { prefs.options(s.lang.folder) }
                MistakesCheckScreen(
                    lang = s.lang,
                    color = colorOf(s.lang),
                    speech = speech,
                    newCheck = {
                        // Wrong options come from the other mistaken words first, then from the whole language.
                        val words = s.lang.mistakenWords(prefs.mistakes(s.lang.folder))
                        val cards = words.map { it.card }
                        val others = s.lang.units.flatMap { it.cards } - cards.toSet()
                        Check(words.map { it.card to it.entry }, cards, others, options.choices, options.checkRepeat)
                    },
                    onCue = { feedback.play(it, feedbackOptions) },
                    // A mistake raises the word's count, as in a race.
                    onMiss = { prefs.addMistake(s.lang.folder, it.id) },
                    onFinish = { cleared ->
                        val now = s.lang.clearWords(prefs.mistakes(s.lang.folder), cleared)
                        prefs.saveMistakes(s.lang.folder, now)
                        val left = s.lang.mistakenWords(now).size
                        feedback.play(if (left == 0) Cue.Record else Cue.Finish, feedbackOptions)
                        left
                    },
                    onDone = {
                        val left = s.lang.mistakenWords(prefs.mistakes(s.lang.folder)).isNotEmpty()
                        screen = if (left) Screen.Mistakes(s.lang) else Screen.Modes(s.lang)
                    },
                )
            }
        }
        profileFor?.let { lang ->
            ProfileSheet(
                profile = profile,
                color = colorOf(lang),
                onSave = { new ->
                    val renamed = profile != null && profile != new
                    prefs.profile = new
                    profile = new
                    profileFor = null
                    if (renamed) scope.launch { ranking.rename(new, prefs.boards) }
                },
                onStats = {
                    profileFor = null
                    screen = Screen.Stats(lang, screen)
                },
                onDelete = {
                    val deleted = !ranking.enabled || ranking.delete(prefs.boards)
                    if (deleted) {
                        prefs.boards.forEach { prefs.saveLastRank(it, null) }
                        prefs.boards = emptySet()
                        prefs.profile = null
                        // Races played so far belonged to the deleted profile: a new one starts afresh.
                        prefs.rankedSince = System.currentTimeMillis()
                        profile = null
                        profileFor = null
                    }
                    deleted
                },
                onDismiss = { profileFor = null },
            )
        }
    }
}
