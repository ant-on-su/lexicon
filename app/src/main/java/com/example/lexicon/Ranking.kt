package com.example.lexicon

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Leaderboards show this many players. */
const val TOP = 20

/** How long to wait for the network before treating the phone as offline. */
private const val NET_MS = 10_000L

/** One leaderboard row: a player's best ranked race in a language. */
data class BoardEntry(val uid: String, val name: String, val avatar: String, val stats: RaceStats)

/** A leaderboard as loaded: the top players, this player's entry and rank (null when unknown), and whether it came from the cache. */
data class Board(val top: List<BoardEntry>, val mine: BoardEntry?, val myRank: Int?, val offline: Boolean)

/**
 * The online leaderboards: anonymous sign-in and Cloud Firestore, one `boards/<language>/entries/<uid>` document per player.
 * Off ([enabled] false) when the app was built without `app/google-services.json`. Nothing here is needed to race,
 * and every call gives up quietly (null, false or the cached list) when the network is missing.
 */
class Ranking(context: Context) {
    private val app: FirebaseApp? = if (BuildConfig.FIREBASE_APP_ID.isEmpty()) null else runCatching {
        FirebaseApp.getApps(context).firstOrNull() ?: FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .build(),
        )
    }.onFailure { Log.w("Lexicon", "Firebase is off", it) }.getOrNull()

    val enabled get() = app != null

    private val auth by lazy { FirebaseAuth.getInstance(app!!) }
    private val db by lazy { FirebaseFirestore.getInstance(app!!) }

    private fun entries(lang: String) = db.collection("boards").document(lang).collection("entries")

    /** The player's anonymous id, signing in when needed; null while offline before the first sign-in. */
    private suspend fun uid(): String? = auth.currentUser?.uid ?: net { auth.signInAnonymously().await().user?.uid }

    /** Uploads [best] as the player's entry when it beats the one online. Returns the player's rank, or null when offline. */
    suspend fun submit(best: RaceStats, profile: Profile): Int? {
        val uid = uid() ?: return null
        val doc = entries(best.language).document(uid)
        val online = net { doc.get().await() }?.getLong("score")
        val score = if (online == null || best.score > online) {
            val write = doc.set(best.toMap() + mapOf("name" to profile.name, "avatar" to profile.avatar))
            // Offline, Firestore keeps the write and sends it later.
            net { write.await() }
            best.score.toLong()
        } else {
            online
        }
        return rank(best.language, score)
    }

    /** The top players of [lang] and this player's place, from the server or else from the last loaded list. */
    suspend fun board(lang: String): Board {
        val uid = uid()
        val query = entries(lang).orderBy("score", Query.Direction.DESCENDING).limit(TOP.toLong())
        val server = net { query.get(Source.SERVER).await() }
        val snapshot = server ?: net { query.get(Source.CACHE).await() }
        val top = snapshot?.documents.orEmpty().mapNotNull(::entry)
        val index = top.indexOfFirst { it.uid == uid }
        if (index >= 0) return Board(top, top[index], index + 1, server == null)
        val source = if (server != null) Source.DEFAULT else Source.CACHE
        val mine = uid?.let { net { entries(lang).document(it).get(source).await() } }?.let(::entry)
        val rank = mine?.takeIf { server != null }?.let { rank(lang, it.stats.score.toLong()) }
        return Board(top, mine, rank, server == null)
    }

    private suspend fun rank(lang: String, score: Long): Int? =
        net { entries(lang).whereGreaterThan("score", score).count().get(AggregateSource.SERVER).await().count.toInt() + 1 }

    /** Puts the new nickname and avatar on the player's entries in [langs]. */
    suspend fun rename(profile: Profile, langs: Set<String>) {
        val uid = auth.currentUser?.uid ?: return
        langs.forEach { lang ->
            val write = entries(lang).document(uid).update(mapOf("name" to profile.name, "avatar" to profile.avatar))
            net { write.await() }
        }
    }

    /** Deletes the player's entries in [langs] and the anonymous account. Needs the network: false when it failed. */
    suspend fun delete(langs: Set<String>): Boolean {
        val user = auth.currentUser ?: return true
        net { langs.forEach { entries(it).document(user.uid).delete().await() } } ?: return false
        // Without the entries, an account that can't be deleted holds nothing; signing out leaves it behind.
        net { user.delete().await() }
        auth.signOut()
        return true
    }

    private fun entry(doc: DocumentSnapshot): BoardEntry? {
        val data = doc.data ?: return null
        val stats = RaceStats.fromMap(data) ?: return null
        return BoardEntry(doc.id, data["name"]?.toString().orEmpty(), data["avatar"]?.toString().orEmpty(), stats)
    }

    /** Runs [block] with a time limit; null when it fails or takes too long. */
    private suspend fun <T> net(block: suspend () -> T): T? = try {
        withTimeoutOrNull(NET_MS) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Lexicon", "Leaderboard call failed", e)
        null
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { task ->
        val error = task.exception
        if (error == null && !task.isCanceled) cont.resume(task.result) else cont.resumeWithException(error ?: CancellationException())
    }
}

/** The stats of every race played on this phone, one JSON object per line. */
class History(context: Context) {
    private val file = File(context.filesDir, "races.jsonl")

    fun all(): List<RaceStats> = runCatching { file.readLines() }.getOrDefault(emptyList()).mapNotNull { line ->
        runCatching { RaceStats.fromMap(JSONObject(line).toMap()) }.getOrNull()
    }

    fun add(stats: RaceStats) {
        runCatching { file.appendText(JSONObject(stats.toMap() + ("ranked" to stats.ranked)).toString() + "\n") }
            .onFailure { Log.w("Lexicon", "Can't save the race", it) }
    }

    /** The best ranked race of [lang] played since [since] with the current formula: the one to have on the leaderboard. */
    fun bestRanked(lang: String, since: Long) = all()
        .filter { it.ranked && it.eligible && it.language == lang && it.formula == Scoring.VERSION && it.date >= since }
        .maxByOrNull { it.score }
}

private fun JSONObject.toMap(): Map<String, Any?> = keys().asSequence().associateWith { key ->
    when (val value = get(key)) {
        is JSONArray -> List(value.length()) { value.get(it) }
        else -> value
    }
}
