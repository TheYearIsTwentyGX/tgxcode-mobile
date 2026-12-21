package com.twentygx.tgxcode.data.model

import kotlinx.serialization.Serializable

/**
 * `GET /api/search`: every session with a message that has all the words, in the
 * rail's order (when you last spoke in it, newest first) — not by relevance.
 *
 * Every field is defaulted, because the bridge adds fields to this answer before the
 * docs catch up, and an older one sends neither [SearchSession.runtime] nor
 * [SearchSession.agent].
 */
@Serializable
data class SearchResponse(
    val query: String = "",
    val terms: List<String> = emptyList(),
    val kinds: List<String> = emptyList(),
    val sessions: List<SearchSession> = emptyList(),
    /** Every session with a hit; [sessions] holds at most the `limit` asked for. */
    val matched: Int = 0,
    /** Some matching sessions were left out of [sessions]. Say so rather than look complete. */
    val truncated: Boolean = false,
    /**
     * Sessions the index could not catch up with in time. They are searched as far as
     * they are indexed, so a non-zero count means the answer may be missing recent text.
     */
    val pending: Int = 0,
    val elapsedMs: Long = 0,
)

@Serializable
data class SearchSession(
    val sessionId: String,
    val runtime: String? = null,
    val agent: SearchAgent? = null,
    val title: String? = null,
    val projectName: String? = null,
    val cwd: String? = null,
    val projectCwd: String? = null,
    val mtimeMs: Long? = null,
    val test: Boolean = false,
    val turns: Int = 0,
    /** Every matching message in the session; [hits] is at most `perSession` of them. */
    val hitCount: Int = 0,
    /** [hitCount] minus what [hits] carries. */
    val more: Int = 0,
    /** In transcript order. */
    val hits: List<SearchHit> = emptyList(),
) {
    /** What the row is called: the session's title, else its project, else a plain word. */
    val displayTitle: String
        get() = title?.takeIf { it.isNotBlank() } ?: projectName?.takeIf { it.isNotBlank() } ?: "Untitled session"
}

/** Who an `assistant` hit is: [name] speaking, not necessarily "Claude". */
@Serializable
data class SearchAgent(
    val name: String? = null,
    val product: String? = null,
)

@Serializable
data class SearchHit(
    /** The turn's id, or null for text before your first message (a compaction summary). */
    val turnId: String? = null,
    /** The turn's offset, a valid `from` for `/range`; 0 when [turnId] is null. */
    val turnOffset: Long = 0,
    /** 1-based; 0 when [turnId] is null. */
    val turnNo: Int = 0,
    /** An event `id`, as `/range` and the tail return them. */
    val eventId: String,
    /** `user`, `assistant` or `tool`. */
    val kind: String = "user",
    val ts: String? = null,
    /** The snippet, already cut; render each as text, never as HTML. */
    val segments: List<SearchSegment> = emptyList(),
) {
    /** Where to scroll to in the conversation this hit belongs to. */
    fun anchor(): ImageAnchor = ImageAnchor(id = eventId, offset = turnOffset, turnId = turnId)
}

@Serializable
data class SearchSegment(
    val text: String = "",
    /** One of the matched words, in its original case. */
    val hit: Boolean = false,
)
