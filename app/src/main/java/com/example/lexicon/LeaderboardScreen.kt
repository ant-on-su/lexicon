package com.example.lexicon

import android.icu.text.BreakIterator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.lexicon.ui.theme.BadRed
import com.example.lexicon.ui.theme.Cream
import com.example.lexicon.ui.theme.Ink
import com.example.lexicon.ui.theme.Muted
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** The built-in avatars to pick from; any other single emoji can be typed. */
val Avatars = listOf(
    "😀", "😎", "🤓", "🥳", "🤩", "😺", "🐶", "🦊", "🐼", "🐨", "🐯", "🦁", "🐸", "🐵", "🦄", "🐙",
    "🦉", "🐧", "🐢", "🐝", "🦋", "🌻", "🌈", "⭐", "🔥", "🚀", "🎸", "⚽", "🍕", "🍩", "🎈", "👾",
)

val NameLength = 2..16

/** True for one emoji: a single character as the user sees it, with no letters, digits or spaces. */
fun isEmoji(text: String): Boolean {
    if (text.isEmpty() || text.length > 16 || text.any { it.isLetterOrDigit() || it.isWhitespace() }) return false
    if (text.codePointAt(0) < 0x2000) return false
    val characters = BreakIterator.getCharacterInstance().apply { setText(text) }
    var count = 0
    while (characters.next() != BreakIterator.DONE) count++
    return count == 1
}

/** The player's avatar and nickname, as a pill that opens the profile. */
@Composable
fun BoxScope.ProfileChip(profile: Profile, onClick: () -> Unit) {
    Row(
        Modifier
            .align(Alignment.TopStart)
            .padding(16.dp)
            .height(56.dp)
            .background(Color.White, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(profile.avatar, fontSize = 28.sp)
        Text(profile.name, Modifier.padding(start = 8.dp), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

/**
 * Making or editing the profile: a nickname and an avatar. An existing profile also offers the stats and deletion;
 * [onDelete] reports whether the profile could be deleted.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileSheet(
    profile: Profile?,
    color: Color,
    onSave: (Profile) -> Unit,
    onStats: () -> Unit,
    onDelete: suspend () -> Boolean,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(profile?.name.orEmpty()) }
    var avatar by remember { mutableStateOf(profile?.avatar ?: Avatars.random()) }
    var custom by remember { mutableStateOf(if (avatar in Avatars) "" else avatar) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val valid = name.trim().length in NameLength
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Cream) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(if (profile == null) "Join the leaderboard" else "My profile", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Text(avatar, fontSize = 72.sp)
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= NameLength.last) name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Nickname (2 to 16 characters)") },
                singleLine = true,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Avatars.forEach { emoji ->
                    Box(
                        Modifier
                            .size(48.dp)
                            .background(if (emoji == avatar) color else Color.White, CircleShape)
                            .clickable { avatar = emoji; custom = "" },
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 26.sp) }
                }
            }
            OutlinedTextField(
                value = custom,
                onValueChange = {
                    custom = it.trim()
                    if (isEmoji(custom)) avatar = custom
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Or type any emoji") },
                isError = custom.isNotEmpty() && !isEmoji(custom),
                singleLine = true,
            )
            ChunkyButton("Save", color, { onSave(Profile(name.trim(), avatar)) }, enabled = valid)
            if (profile != null) {
                ChunkyButton("📊 My stats", Color.White, onStats)
                TextButton({ confirmDelete = true }, enabled = !deleting) {
                    Text(if (deleting) "Deleting…" else "Delete my profile", color = BadRed, fontWeight = FontWeight.Bold)
                }
                if (deleteFailed) Text("Couldn't reach the leaderboard. Try again when online.", color = BadRed, textAlign = TextAlign.Center)
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete my profile?") },
            text = { Text("Your nickname, avatar and all your leaderboard scores are removed. Your race history stays on this phone.") },
            confirmButton = {
                TextButton({
                    confirmDelete = false
                    deleting = true
                    deleteFailed = false
                    scope.launch {
                        deleteFailed = !onDelete()
                        deleting = false
                    }
                }) { Text("Delete", color = BadRed) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/**
 * The top players of [lang] and the player's own place, highlighted, below the top when it isn't in it.
 * [load] runs when the screen opens, when [profile] changes and on pull-to-refresh; offline it gives the last loaded list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaderboardScreen(
    lang: Language,
    color: Color,
    profile: Profile?,
    lastRank: Int?,
    load: suspend () -> Board,
    onProfile: () -> Unit,
) {
    var board by remember { mutableStateOf<Board?>(null) }
    var refreshing by remember { mutableStateOf(true) }
    var details by remember { mutableStateOf<RaceStats?>(null) }
    val scope = rememberCoroutineScope()
    suspend fun refresh() {
        refreshing = true
        board = load()
        refreshing = false
    }
    LaunchedEffect(profile) { refresh() }

    Column(Modifier.fillMaxSize()) {
        Text(
            "🏆 ${lang.name}",
            Modifier.fillMaxWidth().padding(top = 24.dp),
            color = Ink,
            fontSize = 36.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
        )
        val note = when {
            board?.offline == true -> "Offline: the last loaded list"
            profile == null -> "Make a profile to join"
            else -> "Each player's best ranked race · pull to refresh"
        }
        Text(note, Modifier.fillMaxWidth().padding(bottom = 8.dp), color = Muted, textAlign = TextAlign.Center)
        if (profile == null) {
            TextButton(onProfile, Modifier.align(Alignment.CenterHorizontally)) { Text("Make my profile", fontWeight = FontWeight.Bold) }
        }
        PullToRefreshBox(refreshing, { scope.launch { refresh() } }, Modifier.weight(1f).fillMaxWidth()) {
            val b = board
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (b != null && b.top.isEmpty()) {
                    item {
                        Text(
                            if (b.offline) "No list loaded yet. Pull to try again." else "No ranked races yet. Be the first!",
                            Modifier.fillMaxWidth().padding(24.dp),
                            color = Muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                val mine = b?.mine
                items(b?.top.orEmpty(), key = { it.uid }) { entry ->
                    val own = entry.uid == mine?.uid
                    BoardRow(b!!.top.indexOf(entry) + 1, entry, if (own) color else Color.White) {
                        if (own) details = entry.stats
                    }
                }
                if (b != null && mine != null && b.top.none { it.uid == mine.uid }) {
                    item { Text("⋯", Modifier.fillMaxWidth(), color = Muted, textAlign = TextAlign.Center) }
                    item { BoardRow(b.myRank ?: lastRank, mine, color) { details = mine.stats } }
                }
            }
        }
    }
    details?.let { RaceDetails(it, listOf(lang)) { details = null } }
}

@Composable
private fun BoardRow(rank: Int?, entry: BoardEntry, background: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(background, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(rank?.let { "$it" } ?: "–", Modifier.width(36.dp), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Text(entry.avatar, fontSize = 28.sp)
        Text(
            entry.name,
            Modifier.weight(1f).padding(horizontal = 10.dp),
            color = Ink,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Column(horizontalAlignment = Alignment.End) {
            Text("${entry.stats.score}", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Black)
            Text("${formatTime(entry.stats.msPerCard)} / card", color = Muted, fontSize = 12.sp)
        }
    }
}

/** My stats: totals, then per language the best score and every race, newest first. Tapping a race shows its numbers. */
@Composable
fun StatsScreen(races: List<RaceStats>, languages: List<Language>, color: Color) {
    var details by remember { mutableStateOf<RaceStats?>(null) }
    val byLanguage = remember(races) { races.sortedByDescending { it.date }.groupBy { it.language } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text("📊 My stats", Modifier.fillMaxWidth().padding(top = 8.dp), color = Ink, fontSize = 36.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
        }
        item {
            val matches = races.sumOf { it.matches }
            val mistakes = races.sumOf { it.mistakes }
            val accuracy = if (matches + mistakes == 0) 100 else 100 * matches / (matches + mistakes)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Total("${races.size}", "races", color)
                Total("${races.sumOf { it.words }}", "words practised", color)
                Total("$accuracy%", "accuracy", color)
            }
        }
        if (races.isEmpty()) item { Text("No races yet.", Modifier.fillMaxWidth(), color = Muted, textAlign = TextAlign.Center) }
        byLanguage.forEach { (folder, list) ->
            item(key = folder) {
                val name = languages.find { it.folder == folder }?.name ?: folder.replaceFirstChar { it.titlecase(Locale.ROOT) }
                val best = list.filter { it.eligible && it.formula == Scoring.VERSION }.maxOfOrNull { it.score }
                Column(Modifier.padding(top = 16.dp)) {
                    Text(name, color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Black)
                    Text(if (best != null) "Best score: $best" else "No ranked-size race yet", color = Muted, fontWeight = FontWeight.Bold)
                }
            }
            items(list, key = { "$folder/${it.date}" }) { race ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.White, RoundedCornerShape(14.dp))
                        .clickable { details = race }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(shortDate(race.date), Modifier.weight(1f), color = Ink)
                    Text(formatTime(race.totalMs), Modifier.padding(horizontal = 8.dp), color = Muted)
                    Text("${race.accuracy}%", Modifier.padding(horizontal = 8.dp), color = Muted)
                    Text(if (race.ranked && race.eligible) "🏆 ${race.score}" else "${race.score}", color = Ink, fontWeight = FontWeight.Black)
                }
            }
        }
    }
    details?.let { RaceDetails(it, languages) { details = null } }
}

@Composable
private fun RowScope.Total(value: String, label: String, color: Color) {
    Column(
        Modifier.weight(1f).background(color, RoundedCornerShape(18.dp)).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
        Text(label, color = Ink, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

private fun shortDate(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

/** Every number of one race. */
@Composable
fun RaceDetails(stats: RaceStats, languages: List<Language>, onDismiss: () -> Unit) {
    val lang = languages.find { it.folder == stats.language }
    val units = stats.units.map { id -> lang?.units?.find { it.id == id }?.title ?: id }
    val (from, to) = (lang?.name ?: stats.language) to (lang?.translationName ?: "Dutch")
    val rows = listOf(
        "Date" to shortDate(stats.date),
        "Language" to (lang?.name ?: stats.language),
        "Units" to units.joinToString(", "),
        "Direction" to if (stats.reverse) "$to → $from" else "$from → $to",
        "Pairs × rounds" to "${stats.pairs} × ${stats.rounds}",
        "Total time" to formatTime(stats.totalMs),
        "Rounds" to stats.roundsMs.joinToString("  ") { formatTime(it) },
        "Retries" to if (stats.retryMs > 0) formatTime(stats.retryMs) else "none",
        "Cards" to "${stats.cards}",
        "Distinct words" to "${stats.words}",
        "Average level" to String.format(Locale.ROOT, "%.1f", stats.level),
        "Mistakes" to "${stats.mistakes}",
        "Accuracy" to "${stats.accuracy}%",
        "Time per card" to formatTime(stats.msPerCard),
        "Score" to "${stats.score}",
        "Formula" to "v${stats.formula}",
        "App version" to stats.app,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Cream,
        title = { Text("Race", fontWeight = FontWeight.Black) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEach { (label, value) ->
                    Row {
                        Text(label, Modifier.weight(1f), color = Muted)
                        Text(value, Modifier.weight(1.4f), color = Ink, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}
