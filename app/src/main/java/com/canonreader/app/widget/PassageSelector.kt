package com.canonreader.app.widget

import kotlin.random.Random

/**
 * Pure selection logic for picking the next passage for a widget:
 * - Excludes the current post when another is available.
 * - Avoids up to 20 recent selections, dropping the oldest exclusions first when the pool is small.
 * - Prefers a different author than the previous selection when possible.
 * - Picks uniformly among eligible authors first, then among that author's posts so
 *   Shakespeare's larger catalogue does not dominate.
 */
object PassageSelector {

    const val MAX_RECENT = 20

    fun selectNext(
        candidates: List<Pair<Long, String>>,
        currentId: Long?,
        recentIds: List<Long>,
        lastAuthorId: String?,
        random: Random = Random.Default,
    ): Pair<Long, String>? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        val withoutCurrent = if (currentId != null) {
            candidates.filterNot { it.first == currentId }
        } else {
            candidates
        }
        if (withoutCurrent.isEmpty()) return candidates.first()

        // Drop oldest exclusions from recentIds until at least one candidate remains.
        val recent = recentIds.takeLast(MAX_RECENT)
        var pool = emptyList<Pair<Long, String>>()
        for (dropCount in 0..recent.size) {
            val excluded = recent.drop(dropCount).toSet()
            val filtered = withoutCurrent.filterNot { it.first in excluded }
            if (filtered.isNotEmpty()) {
                pool = filtered
                break
            }
        }
        if (pool.isEmpty()) pool = withoutCurrent

        // Prefer a different author from the previous passage when available.
        val differentAuthor = if (lastAuthorId != null) {
            pool.filterNot { it.second == lastAuthorId }
        } else {
            emptyList()
        }
        val effectivePool = differentAuthor.ifEmpty { pool }

        // Uniform over authors first, then uniform over that author's posts.
        val byAuthor = effectivePool.groupBy { it.second }
        val authors = byAuthor.keys.toList()
        val chosenAuthor = authors[random.nextInt(authors.size)]
        val authorPosts = byAuthor.getValue(chosenAuthor)
        return authorPosts[random.nextInt(authorPosts.size)]
    }
}
