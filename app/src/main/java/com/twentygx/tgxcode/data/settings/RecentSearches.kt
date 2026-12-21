package com.twentygx.tgxcode.data.settings

import com.twentygx.tgxcode.core.AppJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/**
 * The searches offered again when the field is empty: plain decisions on a plain list,
 * so the store is only the part that touches disk.
 */
object RecentSearches {
    const val MAX = 10

    /** [query] to the front, the same words anywhere else dropped, the tail cut at [MAX]. */
    fun push(list: List<String>, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return list
        return (listOf(q) + list.filterNot { it.equals(q, ignoreCase = true) }).take(MAX)
    }

    fun remove(list: List<String>, query: String): List<String> = list.filterNot { it == query }

    fun encode(list: List<String>): String = AppJson.encodeToString(ListSerializer(String.serializer()), list)

    /** Anything unreadable is an empty history: a list of conveniences must never throw. */
    fun decode(stored: String?): List<String> {
        if (stored.isNullOrBlank()) return emptyList()
        return runCatching { AppJson.decodeFromString(ListSerializer(String.serializer()), stored) }
            .getOrDefault(emptyList())
            .filter { it.isNotBlank() }
            .take(MAX)
    }
}
