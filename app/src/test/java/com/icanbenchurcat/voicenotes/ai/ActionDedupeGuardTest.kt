// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.ai

import com.icanbenchurcat.voicenotes.data.ActionItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ActionDedupeGuardTest {

    private val zone: ZoneId = ZoneId.of("UTC")

    private fun epochMs(year: Int, month: Int, day: Int, hour: Int = 9, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun duplicateSkip_nearIdenticalTitleAndSameLocalDate_isSkipped() {
        val existing = listOf(
            ActionItem(
                id = 1L,
                noteId = 10L,
                text = "Submit monthly expense report",
                dueAtEpochMs = epochMs(2026, 12, 18, hour = 9),
                done = false
            )
        )
        val candidates = listOf(
            ExtractedAction(
                // Tokens (>3): {"submit", "monthly", "expense", "report"} vs {"submit", "expense", "report"} => 3/4 = 0.75 >= 0.6
                text = "Submit the expense report",
                dueAtEpochMs = epochMs(2026, 12, 18, hour = 17)
            )
        )

        val result = ActionDedupeGuard.filterDuplicates(candidates, existing, zoneId = zone)

        assertTrue(result.kept.isEmpty())
        assertEquals(1, result.skippedCount)
        assertEquals("Submit monthly expense report", result.skipped.single().matchedText)
        assertTrue(result.skipped.single().wordOverlap >= 0.6)
    }

    @Test
    fun duplicateSkip_bothNullDueDates_isSkipped() {
        val existing = listOf(
            ActionItem(
                id = 2L,
                noteId = 10L,
                text = "Order replacement water filters",
                dueAtEpochMs = null,
                done = false
            )
        )
        val candidates = listOf(
            ExtractedAction(text = "Order water filters", dueAtEpochMs = null),
            // Short-token fallback (all words length <= 3)
            ExtractedAction(text = "Pay tax", dueAtEpochMs = null),
            ExtractedAction(text = "Pay tax", dueAtEpochMs = null)
        )

        val result = ActionDedupeGuard.filterDuplicates(candidates, existing, zoneId = zone)

        assertEquals(listOf(ExtractedAction(text = "Pay tax", dueAtEpochMs = null)), result.kept)
        assertEquals(2, result.skippedCount)
    }

    @Test
    fun differentDateKeep_similarTitleOnDifferentDatesOrNullVsDated_isKept() {
        val existing = listOf(
            ActionItem(
                id = 3L,
                noteId = 10L,
                text = "Submit monthly expense report",
                dueAtEpochMs = epochMs(2026, 12, 18, hour = 9),
                done = false
            )
        )
        val candidates = listOf(
            ExtractedAction(
                text = "Submit monthly expense report",
                dueAtEpochMs = epochMs(2026, 12, 19, hour = 9)
            ),
            ExtractedAction(
                text = "Submit monthly expense report",
                dueAtEpochMs = null
            )
        )

        val result = ActionDedupeGuard.filterDuplicates(candidates, existing, zoneId = zone)

        assertEquals(2, result.kept.size)
        assertEquals(0, result.skippedCount)
    }

    @Test
    fun partialOverlapKeep_wordOverlapBelowThresholdOnSameDate_isKept() {
        val existing = listOf(
            ActionItem(
                id = 4L,
                noteId = 10L,
                text = "Review quarterly engineering budget",
                dueAtEpochMs = epochMs(2026, 12, 18),
                done = false
            )
        )
        val candidates = listOf(
            ExtractedAction(
                // Overlap: {"review"} / max(4, 4) = 0.25 < 0.6
                text = "Review dental insurance claim",
                dueAtEpochMs = epochMs(2026, 12, 18)
            )
        )

        val result = ActionDedupeGuard.filterDuplicates(candidates, existing, zoneId = zone)

        assertEquals(1, result.kept.size)
        assertEquals("Review dental insurance claim", result.kept.single().text)
        assertEquals(0, result.skippedCount)
    }

    @Test
    fun completedTask_doesNotBlockCreatingFreshTask() {
        val existing = listOf(
            ActionItem(
                id = 5L,
                noteId = 10L,
                text = "Call the dentist",
                dueAtEpochMs = epochMs(2026, 12, 18),
                done = true
            )
        )
        val candidates = listOf(
            ExtractedAction(
                text = "Call the dentist",
                dueAtEpochMs = epochMs(2026, 12, 18)
            )
        )

        val result = ActionDedupeGuard.filterDuplicates(candidates, existing, zoneId = zone)

        assertEquals(1, result.kept.size)
        assertEquals(0, result.skippedCount)
    }
}
