package com.twentygx.tgxcode.ui.newsession

/**
 * A project that does not exist yet: the folder Start will make, through
 * `POST /api/projects/new`, before it starts the session in it.
 *
 * Made at Start rather than when it is picked, so a form abandoned halfway leaves no
 * empty folder behind on the desktop.
 */
data class NewProjectForm(
    /** Absolute, or `~` — the bridge expands it as a shell would. */
    val parent: String,
    val name: String = "",
    /** `git init -b main` in it. On by default: nearly every project wants one. */
    val git: Boolean = true,
) {
    val path: String get() = "${parent.trimEnd('/')}/${name.trim()}"
}

/**
 * Why [name] cannot be a new folder's name, or null. The bridge checks again and has the
 * last word; this only catches what can be said before a round trip, in the bridge's
 * own terms — one folder, never a path.
 */
fun projectNameProblem(name: String): String? {
    val n = name.trim()
    return when {
        n.isEmpty() -> "Name the project."
        '/' in n || '\\' in n -> "One folder name, without slashes."
        n == "." || n == ".." -> "That is not a folder name."
        n.startsWith(".") -> "A name cannot start with a dot."
        n.toByteArray().size > 255 -> "That name is too long."
        n.any { it.isISOControl() } -> "That name has a control character in it."
        else -> null
    }
}

/**
 * Where a new project could go: the folders your recent projects sit in, the one holding
 * the most first, so `~/Projects` leads for somebody who keeps everything there. `~` is
 * always offered last, as a way out when there is no history yet.
 */
fun projectParents(dirs: List<RecentDir>): List<String> {
    val counts = LinkedHashMap<String, Int>()
    for (dir in dirs) {
        val parent = dir.path.trimEnd('/').substringBeforeLast('/', "")
        if (parent.isEmpty()) continue
        counts[parent] = (counts[parent] ?: 0) + 1
    }
    // sortedByDescending is stable, so equal counts keep newest-activity-first.
    val ranked = counts.entries.sortedByDescending { it.value }.map { it.key }
    return ranked + HOME
}

const val HOME = "~"
