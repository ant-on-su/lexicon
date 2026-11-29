package com.example.lexicon

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.lexicon.ui.theme.Cream
import com.example.lexicon.ui.theme.Ink
import com.example.lexicon.ui.theme.Muted
import com.example.lexicon.ui.theme.SoonGrey
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** One entry of the flat list of all entries of all units, with its position in its unit. */
private class Page(val unit: WordUnit, val entry: Entry, val index: Int)

/**
 * Learn: a short loading animation, then every entry of every unit as a card, one per page.
 * Opens at [start] (unit id, entry id), and reports each page settled on through [onPlace].
 */
@Composable
fun LearnScreen(
    lang: Language,
    color: Color,
    speech: Speech,
    start: Pair<String, String>?,
    onPlace: (unit: String, entry: String) -> Unit,
) {
    var loaded by remember { mutableStateOf(false) }
    // The phone's voice starts up meanwhile.
    LaunchedEffect(Unit) { speech.prepare() }
    if (loaded) Words(lang, color, speech, start, onPlace) else Loading(color) { loaded = true }
}

@Composable
private fun Loading(color: Color, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1200, easing = FastOutSlowInEasing))
        delay(200)
        onDone()
    }
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { progress.value },
                modifier = Modifier.fillMaxSize(),
                color = lerp(color, Ink, 0.15f),
                strokeWidth = 14.dp,
                trackColor = Color.White,
                strokeCap = StrokeCap.Round,
            )
            Icon(painterResource(R.drawable.ic_menu_book), null, Modifier.size(100.dp), tint = Ink)
        }
        Text("${(progress.value * 100).roundToInt()}%", color = Ink, fontSize = 64.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun Words(
    lang: Language,
    color: Color,
    speech: Speech,
    start: Pair<String, String>?,
    onPlace: (unit: String, entry: String) -> Unit,
) {
    val pages = remember(lang) { lang.units.flatMap { unit -> unit.entries.mapIndexed { i, entry -> Page(unit, entry, i) } } }
    if (pages.isEmpty()) {
        Text("No words", Modifier.padding(32.dp), color = Muted)
        return
    }
    val unitStarts = remember(lang) { lang.units.runningFold(0) { at, unit -> at + unit.entries.size } }
    val first = remember(lang) {
        val (unit, entry) = start ?: return@remember 0
        pages.indexOfFirst { it.unit.id == unit && it.entry.id == entry }.takeIf { it >= 0 }
            ?: pages.indexOfFirst { it.unit.id == unit }.coerceAtLeast(0)
    }
    val pager = rememberPagerState(first) { pages.size }
    val page = pages[pager.currentPage]

    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect {
            onPlace(pages[it].unit.id, pages[it].entry.id)
        }
    }

    UnitDrawer(lang, color, page.unit, onPick = { i -> pager.scrollToPage(unitStarts[i]) }) {
        val unitStart = pager.currentPage - page.index
        WordPager(pager, { pages[it].entry }, lang, color, speech, unitStart until unitStart + page.unit.entries.size)
    }
}

/**
 * The word cards of [pager], one [entry] per page, with Previous and Next around a counter of the page among [words].
 * Holding the counter and sliding left or right scrubs through [words] (see [Scrub]). Speech stops at each page.
 * With [onEnd], Next becomes Done on the last page and runs it.
 */
@Composable
fun ColumnScope.WordPager(
    pager: PagerState,
    entry: (Int) -> Entry,
    lang: Language,
    color: Color,
    speech: Speech,
    words: IntRange,
    onEnd: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var scrub by remember { mutableStateOf<Scrub?>(null) }
    var area by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var counter by remember { mutableStateOf<LayoutCoordinates?>(null) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { speech.stop() }
    }
    Box(Modifier.weight(1f).fillMaxWidth().onPlaced { area = it }) {
        HorizontalPager(
            pager,
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp),
            pageSpacing = 12.dp,
        ) { i ->
            WordCard(entry(i), lang, color, speech)
        }
        scrub?.let { ScrubTrack(it, { page -> entry(page).term }, color, Modifier.align(Alignment.BottomCenter)) }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val go = { to: Int -> scope.launch { pager.animateScrollToPage(to) }; Unit }
        StepButton("‹ Previous", Color.White, pager.currentPage > 0, Modifier.weight(1f)) { go(pager.targetPage - 1) }
        val at = scrub?.page ?: pager.currentPage
        val size = words.last - words.first + 1
        val scrubbing = if (size < 2) Modifier else Modifier
            .clearAndSetSemantics {
                contentDescription = "Words"
                stateDescription = "${at - words.first + 1} of $size"
                progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), words.first.toFloat()..words.last.toFloat(), size - 2)
                setProgress { value ->
                    // TalkBack steps by one word; anything in between still moves at least one.
                    val to = (if (value > at) ceil(value) else floor(value)).toInt().coerceIn(words)
                    scope.launch { pager.scrollToPage(to) }
                    true
                }
            }
            .pointerInput(pager, words) {
                fun x(position: Offset) = area!!.localPositionOf(counter!!, position).x
                detectDragGesturesAfterLongPress(
                    onDragStart = { position ->
                        val margin = 20.dp.toPx()
                        val width = area!!.size.width.toFloat()
                        val dense = (width - 2 * margin) / size < 10.dp.toPx()
                        scrub = Scrub(words, pager.currentPage, x(position), margin, width - margin, dense)
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDragEnd = { scrub = null },
                    onDragCancel = { scrub = null },
                    onDrag = { change, _ ->
                        change.consume()
                        val s = scrub ?: return@detectDragGesturesAfterLongPress
                        val to = s.pageAt(x(change.position))
                        if (to != s.page) {
                            s.page = to
                            haptics.performHapticFeedback(
                                if (s.dense) HapticFeedbackType.SegmentFrequentTick else HapticFeedbackType.SegmentTick,
                            )
                            scope.launch { pager.scrollToPage(to) }
                        }
                    },
                )
            }
        Box(
            Modifier
                .width(88.dp)
                .height(48.dp)
                .onPlaced { counter = it }
                .clip(RoundedCornerShape(50))
                .background(Ink.copy(alpha = if (scrub != null) 0.14f else 0.06f))
                .then(scrubbing),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "${at - words.first + 1} / $size",
                color = if (scrub != null) Ink else Muted,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        val last = pager.currentPage == pager.pageCount - 1
        if (last && onEnd != null) StepButton("Done", color, true, Modifier.weight(1f), onEnd)
        else StepButton("Next ›", color, !last, Modifier.weight(1f)) { go(pager.targetPage + 1) }
    }
}

/**
 * A scrub over the pages [words], held from page [from] with the finger at [startX], between the track ends [left]
 * and [right] (x in the pager area). The pages before [from] spread evenly between [left] and [startX], those after
 * between [startX] and [right], so every page is in reach without a jump at the start. [dense]: pages are close together.
 */
private class Scrub(val words: IntRange, val from: Int, startX: Float, val left: Float, val right: Float, val dense: Boolean) {
    val startX = startX.coerceIn(left + 1, right - 1)
    var page by mutableIntStateOf(from)

    fun x(page: Int): Float = when {
        page < from -> left + (startX - left) * (page - words.first) / (from - words.first)
        page > from -> startX + (right - startX) * (page - from) / (words.last - from)
        else -> startX
    }

    fun pageAt(x: Float): Int {
        val at = x.coerceIn(left, right)
        return when {
            at < startX && from > words.first -> from - ((startX - at) / (startX - left) * (from - words.first)).roundToInt()
            at > startX && from < words.last -> from + ((at - startX) / (right - startX) * (words.last - from)).roundToInt()
            else -> from
        }
    }
}

/** The [scrub]'s track with a dot per page and a knob on the current one, under a bubble with its number and [term]. */
@Composable
private fun ScrubTrack(scrub: Scrub, term: (Int) -> String, color: Color, modifier: Modifier) {
    val x = scrub.x(scrub.page)
    Column(modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier
                // Centred over the knob, kept on screen.
                .layout { measurable, constraints ->
                    val bubble = measurable.measure(constraints.copy(minWidth = 0))
                    layout(constraints.maxWidth, bubble.height) {
                        bubble.place((x - bubble.width / 2).roundToInt().coerceIn(0, (constraints.maxWidth - bubble.width).coerceAtLeast(0)), 0)
                    }
                }
                .padding(horizontal = 8.dp)
                .background(Ink, RoundedCornerShape(50))
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${scrub.page - scrub.words.first + 1}", color = Cream.copy(alpha = 0.6f), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(term(scrub.page), color = Cream, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            val y = size.height / 2
            val pad = 16.dp.toPx()
            drawRoundRect(
                Cream,
                Offset(scrub.left - pad, 0f),
                Size(scrub.right - scrub.left + 2 * pad, size.height),
                CornerRadius(size.height / 2),
            )
            drawLine(Ink.copy(alpha = 0.15f), Offset(scrub.left, y), Offset(scrub.right, y), 4.dp.toPx(), StrokeCap.Round)
            for (page in scrub.words) drawCircle(Ink.copy(alpha = 0.4f), 2.5.dp.toPx(), Offset(scrub.x(page), y))
            drawCircle(color, 11.dp.toPx(), Offset(x, y))
            drawCircle(Ink, 11.dp.toPx(), Offset(x, y), style = Stroke(3.dp.toPx()))
        }
    }
}

/**
 * The [current] unit's title and a ☰ button above [content]. The button opens the units drawer from the right,
 * where picking a unit runs [onPick] with its index, then closes the drawer.
 */
@Composable
fun UnitDrawer(
    lang: Language,
    color: Color,
    current: WordUnit,
    onPick: suspend (Int) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }

    // The drawer slides in from the right: laid out right-to-left, with the contents back to the app's direction.
    val direction = LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = drawer.isOpen,
            drawerContent = {
                ModalDrawerSheet(Modifier.width(300.dp), drawerContainerColor = Cream) {
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        UnitList(lang, color, current) { i ->
                            scope.launch {
                                onPick(i)
                                drawer.close()
                            }
                        }
                    }
                }
            },
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            current.title,
                            Modifier.weight(1f),
                            color = Muted,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Chunky(Color.White, { scope.launch { drawer.open() } }, Modifier.size(56.dp), shape = CircleShape, depth = 4.dp) {
                            Text("☰", fontSize = 24.sp, color = Muted)
                        }
                    }
                    content()
                }
            }
        }
    }
}

@Composable
private fun StepButton(text: String, color: Color, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Chunky(if (enabled) color else SoonGrey, onClick, modifier.height(72.dp), enabled, RoundedCornerShape(24.dp), 5.dp) {
        Text(text, color = if (enabled) Ink else Muted, fontSize = 20.sp, fontWeight = FontWeight.Black)
    }
}

/** The units in their original order, with the current one highlighted. Overscroll stretches it like rubber. */
@Composable
private fun UnitList(lang: Language, color: Color, current: WordUnit, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text("Units", Modifier.padding(start = 24.dp, top = 24.dp, bottom = 12.dp), color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Black)
        val list = rememberLazyListState((lang.units.indexOf(current) - 2).coerceAtLeast(0))
        LazyColumn(state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            itemsIndexed(lang.units) { i, unit ->
                val isCurrent = unit.id == current.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(if (isCurrent) color else Color.Transparent)
                        .clickable { onPick(i) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        unit.title,
                        Modifier.weight(1f),
                        color = Ink,
                        fontSize = 18.sp,
                        fontWeight = if (isCurrent) FontWeight.Black else FontWeight.Bold,
                    )
                    Text("${unit.entries.size}", color = Muted, fontSize = 14.sp)
                }
            }
        }
    }
}

/** The term with its forms and gender, every translation, and the example phrases, on a card that scrolls when long. */
@Composable
private fun WordCard(entry: Entry, lang: Language, color: Color, speech: Speech) {
    Box(Modifier.fillMaxSize().padding(vertical = 16.dp)) {
        // A static version of the chunky look: a darker base under a white face.
        val shape = RoundedCornerShape(28.dp)
        Box(Modifier.matchParentSize().padding(top = 6.dp).background(lerp(Color.White, Color.Black, 0.12f), shape))
        Box(Modifier.matchParentSize().padding(bottom = 6.dp).background(Color.White, shape), contentAlignment = Alignment.Center) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(entry.term, color = Ink, fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                val forms = listOfNotNull(entry.gender, entry.forms).joinToString(" · ")
                if (forms.isNotEmpty()) Text(forms, color = Muted, fontSize = 18.sp, textAlign = TextAlign.Center)
                Speaker(entry.speak, entry.audio, lang, speech, color, 76.dp)

                Column(Modifier.padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    entry.translations.forEachIndexed { i, translation ->
                        Text(
                            if (entry.translations.size > 1) "${i + 1}. $translation" else translation,
                            color = Ink,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                    }
                    entry.translationForms?.let { Text(it, color = Muted, fontSize = 18.sp, textAlign = TextAlign.Center) }
                }

                entry.examples.forEach { example ->
                    Column(
                        Modifier.padding(top = 12.dp).fillMaxWidth().background(Cream, RoundedCornerShape(20.dp)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(example.text, Modifier.weight(1f), color = Ink, fontSize = 20.sp, fontStyle = FontStyle.Italic)
                            Speaker(example.speak, example.audio, lang, speech, color, 44.dp)
                        }
                        example.translation?.let { Text(it, color = Muted, fontSize = 18.sp) }
                    }
                }
            }
        }
    }
}

/** Speaks [text], or plays its audio file. Hidden when there is neither a file nor a phone voice for the language. */
@Composable
private fun Speaker(text: String, audio: String, lang: Language, speech: Speech, color: Color, size: Dp) {
    val file = lang.audio[audio]
    val canSpeak = remember(speech.ready, lang.code) { speech.canSpeak(lang.code) }
    if (file == null && !canSpeak) return
    Chunky(color, { speech.say(text, lang.code, file) }, Modifier.size(size), shape = CircleShape, depth = 4.dp) {
        Text("🔊", fontSize = (size.value * 0.4f).sp)
    }
}
