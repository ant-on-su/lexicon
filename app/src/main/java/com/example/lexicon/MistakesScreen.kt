package com.example.lexicon

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.lexicon.ui.theme.Ink
import com.example.lexicon.ui.theme.MistakePink
import com.example.lexicon.ui.theme.MistakeRed
import com.example.lexicon.ui.theme.Muted

/**
 * Correct mistakes: the [mistaken] words as cards. Tapping one opens it as in Learn, with Previous and Next over all of them,
 * until back returns to the list. "Test me" runs [onTest].
 */
@Composable
fun MistakesScreen(lang: Language, color: Color, speech: Speech, mistaken: List<MistakenWord>, onTest: () -> Unit) {
    var open by remember { mutableStateOf<Int?>(null) }
    val grid = rememberLazyGridState()
    // The phone's voice starts up meanwhile.
    LaunchedEffect(Unit) { speech.prepare() }

    val at = open
    if (at != null) {
        val pager = rememberPagerState(at) { mistaken.size }
        // Back at the list, the last word shown is in view.
        val close = {
            grid.requestScrollToItem(pager.currentPage)
            open = null
        }
        BackHandler(onBack = close)
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 24.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Chunky(Color.White, close, Modifier.height(56.dp), shape = RoundedCornerShape(50), depth = 4.dp) {
                    Text("‹ All mistakes", Modifier.padding(horizontal = 20.dp), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Black)
                }
                Text(
                    mistaken[pager.currentPage].unit.title,
                    Modifier.weight(1f).padding(start = 16.dp),
                    color = Muted,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            WordPager(pager, { mistaken[it].entry }, lang, color, speech, "${pager.currentPage + 1} / ${mistaken.size}")
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Text("Mistakes", Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp), color = Ink, fontSize = 34.sp, fontWeight = FontWeight.Black)
            Text(
                if (mistaken.isEmpty()) "None left" else "${words(mistaken.size)} · tap one to learn it",
                Modifier.padding(horizontal = 24.dp),
                color = Muted,
                fontSize = 16.sp,
            )
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp),
                Modifier.weight(1f).fillMaxWidth(),
                state = grid,
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(mistaken, key = { _, word -> word.card.id }) { i, word -> WordTile(word) { open = i } }
            }
            Chunky(
                color,
                onTest,
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp).height(72.dp),
                enabled = mistaken.isNotEmpty(),
                shape = RoundedCornerShape(24.dp),
                depth = 5.dp,
            ) {
                Text("Test me", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

/** A mistaken word's term and translation, with its mistakes in a badge: red once it's poorly learned. */
@Composable
private fun WordTile(word: MistakenWord, onClick: () -> Unit) {
    Chunky(Color.White, onClick, Modifier.fillMaxWidth().height(120.dp), shape = RoundedCornerShape(24.dp), depth = 5.dp) {
        Column(
            Modifier.padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FitText(AnnotatedString(word.entry.term), maxSize = 24.sp, maxLines = 2)
            FitText(
                AnnotatedString(word.entry.translations.joinToString("; ")),
                maxSize = 15.sp,
                maxLines = 1,
                color = Muted,
                weight = FontWeight.Medium,
            )
        }
        Text(
            "✕ ${word.mistakes}",
            Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .background(if (word.mistakes >= POORLY_LEARNED) MistakeRed else MistakePink, RoundedCornerShape(50))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            color = Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
        )
    }
}

/** Words answered without a mistake or a hint that took away an option. */
private val Check.cleared get() = cards.filter { it !in mistakes && it !in hints }

/**
 * "Test me": the check made by [newCheck], over the mistaken words. At the end, [onFinish] gets the words answered without
 * a mistake or a hint, to clear them, and returns how many mistaken words are left. Then the outcome, and Again over those left.
 */
@Composable
fun MistakesCheckScreen(
    lang: Language,
    color: Color,
    speech: Speech,
    newCheck: () -> Check,
    onCue: (Cue) -> Unit,
    onMiss: (Card) -> Unit,
    onFinish: (cleared: List<Card>) -> Int,
    onDone: () -> Unit,
) {
    var round by remember { mutableIntStateOf(0) }
    val check = remember(round) { newCheck() }
    var left by remember(round) { mutableIntStateOf(0) }
    // The phone's voice starts up meanwhile.
    LaunchedEffect(Unit) { speech.prepare() }

    Column(Modifier.fillMaxSize()) {
        // As high as Check's unit row, so the words sit at the same place.
        Box(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 16.dp).height(56.dp), contentAlignment = Alignment.CenterStart) {
            Text("Mistakes", color = Muted, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        val question = check.question
        if (question == null) {
            Corrected(check, left, color, onAgain = { round++ }, onDone)
        } else {
            key(question) {
                Asking(check, question, lang, speech, onCue, onMiss, onFinish = { left = onFinish(check.cleared) })
            }
        }
    }
}

/** The end of a test: the words corrected, or applause when none are left, and the mistakes and hints per word. */
@Composable
private fun ColumnScope.Corrected(check: Check, left: Int, color: Color, onAgain: () -> Unit, onDone: () -> Unit) {
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val cleared = check.cleared.size
            if (left == 0) {
                Applause()
                Banner("🎉 All clear!", color)
                Text("${words(cleared)} corrected", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            } else {
                Text(
                    "$cleared of ${words(check.cards.size)} corrected",
                    color = Ink,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
                Text("${words(left)} to go", color = Muted, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Counts("Mistakes", check.mistakes)
                Counts("Hints", check.hints)
                ChunkyButton("Again", color, onAgain, note = words(left))
            }
            ChunkyButton("Done", Color.White, onDone)
        }
        if (left == 0) Confetti(pieces = 260)
    }
}
