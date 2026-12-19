// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.icanbenchurcat.voicenotes.data.AppDatabase
import com.icanbenchurcat.voicenotes.data.StorageRetentionManager
import com.icanbenchurcat.voicenotes.ui.NoteCardFormatting
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class DebugSeedInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AppDatabase.get(context).clearAllTables()
        runBlocking {
            StorageRetentionManager.fromContext(context).setDeveloperModeEnabled(true)
        }
    }

    @After
    fun tearDown() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AppDatabase.get(context).clearAllTables()
        runBlocking {
            StorageRetentionManager.fromContext(context).setDeveloperModeEnabled(false)
        }
    }

    @Test
    fun debugSeed_populatesAllBucketsTiersActionsTags_andCanClearAndReseed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = AppDatabase.get(context).noteDao()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("No voice notes yet")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("No voice notes yet")
            .assertIsDisplayed()
        composeRule.onNodeWithText(
            "Tap Record for a voice note, or tap the camera button to scan a handwritten list or receipt. Everything stays private on this device and sorts automatically into Notes and Tasks."
        ).assertIsDisplayed()

        // Verify Developer options is inside the TopAppBar (not an emoji top strip)
        assertTrue(composeRule.onAllNodesWithText("🛠").fetchSemanticsNodes().isEmpty())
        val devNode = composeRule.onNodeWithContentDescription("Developer options")
        devNode.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val titleBounds = composeRule.onNodeWithText("Open & Shut").fetchSemanticsNode().boundsInRoot
        val devBounds = devNode.fetchSemanticsNode().boundsInRoot
        val titleCenterY = (titleBounds.top + titleBounds.bottom) / 2f
        val devCenterY = (devBounds.top + devBounds.bottom) / 2f
        assertTrue(
            "Developer options should align inside root TopAppBar",
            abs(titleCenterY - devCenterY) <= devBounds.height
        )

        // Verify Developer options appears in Tasks and Settings TopAppBar too
        composeRule.onNodeWithText("Tasks").performClick()
        composeRule.onNodeWithContentDescription("Developer options").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.onNodeWithText("Offline AI & Storage").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Developer options").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Navigate back").performClick()
        composeRule.onNodeWithText("Notes").performClick()

        // 1. Tap 'Seed sample data' via Developer options overflow menu
        composeRule.onNodeWithContentDescription("Developer options").performClick()
        composeRule.onNodeWithContentDescription("Seed sample data").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { dao.observeAll().first().size == 6 } &&
                composeRule.onAllNodesWithTag("notes_list").fetchSemanticsNodes().isNotEmpty()
        }

        // 2. Verify DB contents cover all 5 default buckets, Tier 1 no-transcript, actions (done & not done), and tags on >= 2 notes
        var expectedFormattedDue = ""
        runBlocking {
            val notes = dao.observeAll().first()
            val bucketsCovered = notes.map { it.bucketKind }.toSet()
            assertEquals(setOf("IDEA", "TASK", "LIST", "NOTE", "INBOX"), bucketsCovered)

            val tier1Notes = notes.filter { it.tierUsed == "MINIMAL" && it.transcript.isEmpty() }
            assertEquals(1, tier1Notes.size)

            val taskNote = notes.first { it.bucketKind == "TASK" }
            val actions = dao.actionsFor(taskNote.id)
            assertTrue(actions.any { it.done })
            assertTrue(actions.any { !it.done })

            val electricianAction = actions.first { it.text.contains("Call electrician") }
            assertNotNull(electricianAction.dueAtEpochMs)
            val dueAtMs = electricianAction.dueAtEpochMs!!
            val dueDateTime = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(dueAtMs),
                ZoneId.systemDefault()
            )
            assertEquals(DayOfWeek.FRIDAY, dueDateTime.dayOfWeek)
            assertEquals(17, dueDateTime.hour)
            assertEquals(0, dueDateTime.minute)
            expectedFormattedDue = "Due: ${NoteCardFormatting.formatDueDate(dueAtMs)}"

            val notesWithTags = notes.count { dao.tagsFor(it.id).isNotEmpty() }
            assertTrue("Expected tags on at least 2 notes, got $notesWithTags", notesWithTags >= 2)
        }

        // Verify shared due date formatting on Tasks tab matches NoteDetailScreen
        composeRule.onNodeWithTag("tab_tasks").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(expectedFormattedDue).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(expectedFormattedDue).assertIsDisplayed()
        composeRule.onNodeWithTag("tab_notes").performClick()

        // 3. Scroll to and open the TASK note detail screen and verify tags & action items render
        composeRule.onNodeWithTag("notes_list").performScrollToNode(hasText("Kitchen electrical work"))
        composeRule.onNodeWithText("Kitchen electrical work").assertIsDisplayed()
        composeRule.onNodeWithText("Kitchen electrical work").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Call electrician about kitchen wiring")
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("#errands").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("#renovation").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Call electrician about kitchen wiring").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(expectedFormattedDue).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Pick up 14-gauge copper wire from Home Depot").performScrollTo().assertIsDisplayed()

        // 4. Clear data and re-seed without reinstalling
        composeRule.onNodeWithContentDescription("Developer options").performClick()
        composeRule.onNodeWithContentDescription("Clear seed data").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { dao.observeAll().first().isEmpty() }
        }

        composeRule.onNodeWithContentDescription("Developer options").performClick()
        composeRule.onNodeWithContentDescription("Seed sample data").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { dao.observeAll().first().size == 6 }
        }
    }
}
