package com.twentygx.tgxcode.data.repo

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.core.ago
import com.twentygx.tgxcode.data.model.Overview
import com.twentygx.tgxcode.data.model.SessionSummary
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant

/**
 * The last sessions list and board this phone heard from one bridge, kept on disk so a
 * cold start can paint at once instead of sitting empty until the bridge answers.
 *
 * **Keyed by [origin].** Pairing with a different bridge must never show the last one's
 * sessions, so a snapshot read back under any other origin is no snapshot at all
 * ([SnapshotRules.decode]).
 *
 * The [board] is stored already [read-only][SnapshotRules.readOnly]: an ask in it may
 * have been answered, denied or timed out hours ago, and a card that still offered
 * Allow would send a decision for a request the bridge has long since forgotten.
 */
@Serializable
data class SessionSnapshot(
    val origin: String,
    /** Epoch millis of the save — the "updated 5m ago" on the Sessions screen. */
    val savedAt: Long,
    val sessions: List<SessionSummary> = emptyList(),
    val board: Overview? = null,
    /**
     * Bumped when the shape changes in a way old files cannot be read as. A mismatch
     * reads as no snapshot: a cache that is wrong costs more than a second of blank.
     * Always written — [AppJson] leaves defaults out, and a file with no version would
     * read back as whatever the *current* default is.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault
    val version: Int = SnapshotRules.VERSION,
)

/** The pure half of the snapshot: what goes in, and whether what comes out may be shown. */
object SnapshotRules {

    const val VERSION = 1

    /**
     * A board with nothing on it that can be answered.
     *
     * Every card's ask goes, with the `askFor` that only means something beside one;
     * `waiting` goes to zero with them, since it counts exactly those asks and the tab
     * badge reads it. The cards themselves stay — "Stopped with an error" or "Running"
     * an hour ago is still worth seeing, and Open on one reads the session afresh.
     *
     * Sudo and secret asks ride the same slot, so this takes them too.
     */
    fun readOnly(board: Overview): Overview = board.copy(
        sessions = board.sessions.map { it.copy(ask = null, askFor = null) },
        recent = board.recent.map { it.copy(ask = null, askFor = null) },
        waiting = 0,
    )

    fun encode(snapshot: SessionSnapshot): String =
        AppJson.encodeToString(
            SessionSnapshot.serializer(),
            snapshot.copy(board = snapshot.board?.let(::readOnly)),
        )

    /**
     * The snapshot in [text], if it belongs to [origin] — else null.
     *
     * Null as well for anything unreadable or from another [SessionSnapshot.version]: a
     * half-written or older file is not worth an exception on the way to first paint.
     * The board is made [readOnly] again on the way *out* too, so a file written by a
     * build that forgot to is still safe to draw.
     */
    fun decode(text: String?, origin: String?): SessionSnapshot? {
        if (text.isNullOrBlank() || origin.isNullOrBlank()) return null
        val snapshot = runCatching { AppJson.decodeFromString(SessionSnapshot.serializer(), text) }
            .getOrNull() ?: return null
        if (snapshot.version != VERSION) return null
        if (!sameOrigin(snapshot.origin, origin)) return null
        return snapshot.copy(board = snapshot.board?.let(::readOnly))
    }

    /**
     * Scheme and host are case-insensitive and a trailing slash is not a different
     * bridge, so neither should cost a cold start its paint. Anything else — another
     * host, another port, http against https — is a different bridge.
     */
    fun sameOrigin(a: String, b: String): Boolean =
        a.trim().trimEnd('/').equals(b.trim().trimEnd('/'), ignoreCase = true)

    /** "Showing cached sessions · updated 5m ago", for the line over the list. */
    fun cachedLine(savedAt: Long, now: Long): String {
        val age = ago(savedAt, Instant.ofEpochMilli(now))
        return if (age.isEmpty()) "Showing cached sessions" else "Showing cached sessions · updated $age ago"
    }
}

/** Where the snapshot lives. An interface so the keeper can be tested without a disk. */
interface SnapshotPersistence {
    fun read(): String?
    fun write(text: String)
    fun delete()
}

/**
 * One file, replaced whole.
 *
 * Written beside itself and renamed over, so a process killed mid-write leaves the last
 * good snapshot rather than half of a new one — rename is atomic within a directory.
 * Blocking: call it off the main thread.
 *
 * Lives under `files/snapshot`, which `data_extraction_rules.xml` keeps out of cloud
 * backups and device transfers: session titles and last prompts are the user's work,
 * and a restored copy would be a stale cache for a bridge the new phone is not paired
 * with anyway.
 */
class FileSnapshotPersistence(private val file: File) : SnapshotPersistence {

    override fun read(): String? = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull()

    override fun write(text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            // Not expected on Android's filesystems, but a stale snapshot beats none.
            file.delete()
            tmp.renameTo(file)
        }
    }

    override fun delete() {
        file.delete()
        File(file.parentFile, file.name + ".tmp").delete()
    }
}
