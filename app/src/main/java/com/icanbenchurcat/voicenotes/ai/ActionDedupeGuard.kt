// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.ai

import com.icanbenchurcat.voicenotes.data.ActionItem
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Details of a candidate action item skipped by [ActionDedupeGuard] because
 * an open task (or earlier incoming item) already matches its title and due date.
 */
data class SkippedActionDuplicate(
    val candidate: ExtractedAction,
    val matchedText: String,
    val matchedDueAtEpochMs: Long?,
    val wordOverlap: Double
)

/**
 * Result of filtering candidate extracted actions against existing open tasks.
 */
data class DedupeResult(
    val kept: List<ExtractedAction>,
    val skipped: List<SkippedActionDuplicate>
) {
    val skippedCount: Int get() = skipped.size
}

/**
 * Deterministic guard preventing near-identical open tasks from being recreated
 * across notes or within the same extraction batch while preserving similar
 * tasks on different due dates and completed tasks (`done == true`).
 */
object ActionDedupeGuard {
    const val DEFAULT_OVERLAP_THRESHOLD = 0.6

    private val nonAlphanumericRegex = Regex("[^a-z0-9]+")

    private data class KnownTask(
        val text: String,
        val dueAtEpochMs: Long?,
        val tokens: Set<String>
    )

    internal fun tokenizeTitle(title: String): Set<String> {
        val allTokens = title
            .lowercase(Locale.ROOT)
            .split(nonAlphanumericRegex)
            .filter { it.isNotEmpty() }
            .toSet()
        val longTokens = allTokens.filterTo(mutableSetOf()) { it.length > 3 }
        return if (longTokens.isNotEmpty()) longTokens else allTokens
    }

    internal fun wordOverlapRatio(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersectionSize = a.count { it in b }
        return intersectionSize.toDouble() / maxOf(a.size, b.size).toDouble()
    }

    internal fun hasSameDueDate(
        aEpochMs: Long?,
        bEpochMs: Long?,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (aEpochMs == null && bEpochMs == null) return true
        if (aEpochMs == null || bEpochMs == null) return false
        val dateA = Instant.ofEpochMilli(aEpochMs).atZone(zoneId).toLocalDate()
        val dateB = Instant.ofEpochMilli(bEpochMs).atZone(zoneId).toLocalDate()
        return dateA == dateB
    }

    fun filterDuplicates(
        candidates: List<ExtractedAction>,
        existingOpenTasks: List<ActionItem>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        overlapThreshold: Double = DEFAULT_OVERLAP_THRESHOLD
    ): DedupeResult {
        val known = existingOpenTasks
            .asSequence()
            .filter { !it.done }
            .mapNotNull { item ->
                val trimmed = item.text.trim()
                if (trimmed.isEmpty()) null
                else KnownTask(trimmed, item.dueAtEpochMs, tokenizeTitle(trimmed))
            }
            .toMutableList()

        val kept = mutableListOf<ExtractedAction>()
        val skipped = mutableListOf<SkippedActionDuplicate>()

        for (rawCandidate in candidates) {
            val trimmedText = rawCandidate.text.trim()
            if (trimmedText.isEmpty()) continue
            val candidate = if (trimmedText == rawCandidate.text) {
                rawCandidate
            } else {
                rawCandidate.copy(text = trimmedText)
            }
            val candidateTokens = tokenizeTitle(trimmedText)

            var matchedKnown: KnownTask? = null
            var matchedOverlap = 0.0
            for (item in known) {
                if (!hasSameDueDate(item.dueAtEpochMs, candidate.dueAtEpochMs, zoneId)) {
                    continue
                }
                val overlap = wordOverlapRatio(item.tokens, candidateTokens)
                if (overlap >= overlapThreshold) {
                    matchedKnown = item
                    matchedOverlap = overlap
                    break
                }
            }

            if (matchedKnown != null) {
                skipped += SkippedActionDuplicate(
                    candidate = candidate,
                    matchedText = matchedKnown.text,
                    matchedDueAtEpochMs = matchedKnown.dueAtEpochMs,
                    wordOverlap = matchedOverlap
                )
            } else {
                kept += candidate
                known += KnownTask(trimmedText, candidate.dueAtEpochMs, candidateTokens)
            }
        }

        return DedupeResult(kept = kept, skipped = skipped)
    }
}
