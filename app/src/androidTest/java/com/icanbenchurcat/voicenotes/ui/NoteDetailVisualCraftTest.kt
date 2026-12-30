// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.icanbenchurcat.voicenotes.data.Bucket
import com.icanbenchurcat.voicenotes.data.Note
import com.icanbenchurcat.voicenotes.data.NoteSourceType
import com.icanbenchurcat.voicenotes.data.NoteStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteDetailVisualCraftTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun noteDetail_displaysSuggestedBucketBadge_tagChips_andStagePills() {
        val note = Note(
            id = 10L,
            createdAtEpochMs = 1000L,
            audioPath = "/fake/10.m4a",
            title = "Hardware review note",
            transcript = "Order new USB cables",
            bucketKind = "TASK",
            tierUsed = "CORE",
            stageStatus = "transcribe:OK,bucket:OK,actions:OK",
            status = NoteStatus.NEEDS_REVIEW.name
        )
        val buckets = listOf(
            Bucket("TASK", "Tasks"),
            Bucket("IDEA", "Ideas")
        )

        composeTestRule.setContent {
            NoteDetailScreen(
                note = note,
                buckets = buckets,
                tags = listOf("hardware", "cables"),
                onConfirmOrChangeBucket = {}
            )
        }

        // Suggested bucket chip label & tonal tag
        composeTestRule.onNodeWithText("Tasks (Suggested)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("suggested_bucket_chip").assertIsDisplayed()
        composeTestRule.onNodeWithText("Confirm filing in Tasks").assertIsDisplayed()

        // Tag chip components
        composeTestRule.onNodeWithText("#hardware").assertIsDisplayed()
        composeTestRule.onNodeWithText("#cables").assertIsDisplayed()

        // Processing status developer telemetry is hidden by default
        composeTestRule.onNodeWithText("Processing status").assertDoesNotExist()
        composeTestRule.onNodeWithText("Transcribe: OK").assertDoesNotExist()
        composeTestRule.onNodeWithText("Bucket: OK").assertDoesNotExist()
        composeTestRule.onNodeWithText("Actions: OK").assertDoesNotExist()

        // Assert 48dp minimum touch targets
        composeTestRule.onNodeWithText("Tasks (Suggested)").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithText("#hardware").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithContentDescription("Edit note").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithContentDescription("Share note").assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithContentDescription("More options").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun noteDetail_developerModeEnabled_displaysProcessingStatusPills() {
        val note = Note(
            id = 14L,
            createdAtEpochMs = 1000L,
            audioPath = "/fake/14.m4a",
            title = "Dev telemetry note",
            transcript = "Order new USB cables",
            bucketKind = "TASK",
            tierUsed = "CORE",
            stageStatus = "transcribe:OK,bucket:OK,actions:OK",
            status = NoteStatus.SORTED.name
        )

        composeTestRule.setContent {
            NoteDetailScreen(
                note = note,
                isDeveloperModeEnabled = true,
                onConfirmOrChangeBucket = {}
            )
        }

        composeTestRule.onNodeWithText("Processing status").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Transcribe: OK").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Bucket: OK").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Actions: OK").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun noteDetail_developerModeEnabled_formatsLowConfidenceAsPlainLanguage() {
        val note = Note(
            id = 15L,
            createdAtEpochMs = 1000L,
            audioPath = "",
            title = "Low confidence bucket note",
            transcript = "Check ambiguous filing",
            bucketKind = "INBOX",
            tierUsed = "CORE",
            stageStatus = "transcribe:OK,bucket:LOW_CONFIDENCE",
            status = NoteStatus.NEEDS_REVIEW.name
        )

        composeTestRule.setContent {
            NoteDetailScreen(
                note = note,
                isDeveloperModeEnabled = true,
                onConfirmOrChangeBucket = {}
            )
        }

        composeTestRule.onNodeWithText("Processing status").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Bucket: Needs confirmation").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Bucket: LOW_CONFIDENCE").assertDoesNotExist()
    }

    @Test
    fun noteDetail_topBarActions_shareAndOverflowDelete() {
        val note = Note(
            id = 20L,
            createdAtEpochMs = 1000L,
            audioPath = "/fake/20.m4a",
            title = "Top bar actions note",
            transcript = "Testing share and delete",
            bucketKind = "TASK",
            tierUsed = "CORE",
            stageStatus = "",
            status = NoteStatus.SORTED.name
        )
        var sharedText = false
        var sharedAudio = false
        var deletedNote = false

        composeTestRule.setContent {
            NoteDetailScreen(
                note = note,
                hasAudioFile = true,
                onShareText = { sharedText = true },
                onShareAudio = { sharedAudio = true },
                onDeleteNote = { deletedNote = true }
            )
        }

        // Top bar Share icon action
        composeTestRule.onNodeWithContentDescription("Share note").assertIsDisplayed().performClick()
        // Dropdown displays Share text and Share audio options
        composeTestRule.onNodeWithText("Share text").assertIsDisplayed().performClick()
        assertTrue("Share text callback should be invoked", sharedText)

        // Overflow menu for Delete
        composeTestRule.onNodeWithContentDescription("More options").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Delete note").assertIsDisplayed().performClick()

        // Confirmation dialog is shown
        composeTestRule.onNodeWithText("Delete note?").assertIsDisplayed()
        val cancelDeleteButton = composeTestRule.onNodeWithContentDescription("Cancel delete note")
            .assertIsDisplayed()
        assertNull(
            "Cancel delete button should clear child Text semantics to avoid duplicate TalkBack announcement",
            cancelDeleteButton.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)
        )
        val confirmDeleteButton = composeTestRule.onNodeWithContentDescription("Confirm delete note")
            .assertIsDisplayed()
        assertNull(
            "Confirm delete button should clear child Text semantics to avoid duplicate TalkBack announcement",
            confirmDeleteButton.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)
        )
        confirmDeleteButton.performClick()
        assertTrue("onDeleteNote callback should be invoked", deletedNote)
    }

    @Test
    fun noteDetail_shareIcon_withoutAudio_invokesShareTextDirectly() {
        val note = Note(
            id = 21L,
            createdAtEpochMs = 1000L,
            audioPath = "",
            title = "Text only note",
            transcript = "Only text here",
            bucketKind = "NOTE",
            tierUsed = "CORE",
            stageStatus = "",
            status = NoteStatus.SORTED.name
        )
        var sharedText = false

        composeTestRule.setContent {
            NoteDetailScreen(
                note = note,
                hasAudioFile = false,
                onShareText = { sharedText = true }
            )
        }

        // Tapping Share note directly shares text when no audio file exists
        composeTestRule.onNodeWithContentDescription("Share note").assertIsDisplayed().performClick()
        assertTrue("Share text callback should be invoked directly", sharedText)
    }

    @Test
    fun noteDetail_needsReview_prominentConfirmFilingAction() {
        val note = Note(
            id = 22L,
            createdAtEpochMs = 1000L,
            audioPath = "",
            title = "Review note",
            transcript = "Needs confirmation",
            bucketKind = "TASK",
            tierUsed = "CORE",
            stageStatus = "",
            status = NoteStatus.NEEDS_REVIEW.name
        )
        var confirmedBucket: String? = null

        composeTestRule.setContent {
            NoteDetailScreen(
                note = note,
                onConfirmOrChangeBucket = { confirmedBucket = it }
            )
        }

        // The single prominent human-facing "Confirm filing in Tasks" action
        composeTestRule.onNodeWithText("Confirm filing in Tasks").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Confirm bucket filing")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals("TASK", confirmedBucket)
        composeTestRule.onNodeWithText("Filed in Tasks").assertIsDisplayed()
    }

    @Test
    fun noteDetail_tappingBucketChip_showsConfirmationSnackbar() {
        val note = Note(
            id = 23L,
            createdAtEpochMs = 1000L,
            audioPath = "",
            title = "Re-file note",
            transcript = "Actually this is an idea",
            bucketKind = "TASK",
            tierUsed = "CORE",
            stageStatus = "",
            status = NoteStatus.SORTED.name
        )
        val buckets = listOf(
            Bucket("TASK", "Tasks"),
            Bucket("IDEA", "Ideas")
        )
        var confirmedBucket: String? = null

        composeTestRule.setContent {
            NoteDetailScreen(
                note = note,
                buckets = buckets,
                onConfirmOrChangeBucket = { confirmedBucket = it }
            )
        }

        composeTestRule.onNodeWithContentDescription("File in Ideas").performClick()

        assertEquals("IDEA", confirmedBucket)
        composeTestRule.onNodeWithText("Filed in Ideas").assertIsDisplayed()
    }

    @Test
    fun noteDetail_bucketPills_have48dpTargets_8dpSeparation_andOutlineContrast() {
        val note = Note(
            id = 11L,
            createdAtEpochMs = 1000L,
            audioPath = "/fake/11.m4a",
            title = "Pill sizing note",
            transcript = "Check the pills",
            bucketKind = "TASK",
            tierUsed = "CORE",
            stageStatus = "",
            status = NoteStatus.SORTED.name
        )
        val buckets = listOf(
            Bucket("TASK", "Tasks"),
            Bucket("IDEA", "Ideas"),
            Bucket("LIST", "Lists")
        )
        var density: Density? = null
        var outline = Color.Unspecified
        var background = Color.Unspecified

        composeTestRule.setContent {
            density = LocalDensity.current
            outline = MaterialTheme.colorScheme.outline
            background = MaterialTheme.colorScheme.background
            NoteDetailScreen(note = note, buckets = buckets, onConfirmOrChangeBucket = {})
        }

        // Selected (Tasks) and unselected (Ideas, Lists) pills all meet 48dp.
        listOf("Tasks", "Ideas", "Lists").forEach {
            composeTestRule.onNodeWithText(it).assertHeightIsAtLeast(48.dp)
        }

        // At least 8dp lateral separation between neighbouring pills.
        val d = density!!
        val tasks = composeTestRule.onNodeWithText("Tasks").fetchSemanticsNode().boundsInRoot
        val ideas = composeTestRule.onNodeWithText("Ideas").fetchSemanticsNode().boundsInRoot
        val lists = composeTestRule.onNodeWithText("Lists").fetchSemanticsNode().boundsInRoot
        val minGapPx = with(d) { 8.dp.toPx() }
        assertTrue("Tasks/Ideas gap ${ideas.left - tasks.right}px < $minGapPx", ideas.left - tasks.right >= minGapPx - 0.5f)
        assertTrue("Ideas/Lists gap ${lists.left - ideas.right}px < $minGapPx", lists.left - ideas.right >= minGapPx - 0.5f)

        // Unselected pill outline keeps >= 3:1 contrast against the container (WCAG 1.4.11).
        assertTrue("Outline contrast ${contrast(outline, background)} < 3.0", contrast(outline, background) >= 3.0)
    }

    @Test
    fun noteDetail_whenAudioFileMissing_surfacesCalmNeutralCaptionWithInfoIcon() {
        val note = Note(
            id = 12L,
            createdAtEpochMs = 1000L,
            audioPath = "/missing/audio_file.m4a",
            title = "Missing audio note",
            transcript = "Transcript content",
            bucketKind = "IDEA",
            tierUsed = "CORE",
            stageStatus = "",
            status = NoteStatus.SORTED.name
        )

        var neutralColor = Color.Unspecified
        var errorColor = Color.Unspecified

        composeTestRule.setContent {
            neutralColor = MaterialTheme.colorScheme.onSurfaceVariant
            errorColor = MaterialTheme.colorScheme.error
            NoteDetailScreen(
                note = note,
                buckets = listOf(Bucket("IDEA", "Ideas")),
                hasAudioFile = false,
                onConfirmOrChangeBucket = {}
            )
        }

        // Playback card header is surfaced
        composeTestRule.onNodeWithText("Original audio").assertIsDisplayed()
        // Calm neutral info icon and caption are surfaced instead of error-red
        composeTestRule.onNodeWithTag("audio_missing_info_icon").assertIsDisplayed()
        composeTestRule.onNodeWithText("Audio recording not available on device").assertIsDisplayed()

        val captionNode = composeTestRule.onNodeWithTag("audio_missing_caption").fetchSemanticsNode()
        val layoutResults = mutableListOf<TextLayoutResult>()
        captionNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layoutResults)
        assertTrue(layoutResults.isNotEmpty())
        val captionColor = layoutResults.first().layoutInput.style.color
        assertEquals(neutralColor, captionColor)
        assertTrue("Missing audio caption should not use error red", captionColor != errorColor)
    }

    @Test
    fun noteDetail_withValidAudio_showsDurationBeforePlayPressed() {
        val note = Note(
            id = 13L,
            createdAtEpochMs = 1000L,
            audioPath = "/valid/audio_file.m4a",
            title = "Recorded note",
            transcript = "I need to do something sweet for Sarah this week.",
            bucketKind = "TASK",
            tierUsed = "CORE",
            stageStatus = "",
            status = NoteStatus.SORTED.name
        )

        composeTestRule.setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val playbackState = androidx.compose.runtime.remember {
                com.icanbenchurcat.voicenotes.audio.AudioPlaybackState(
                    audioPath = note.audioPath,
                    coroutineScope = scope,
                    fileExistsChecker = { true },
                    durationReader = { 65_000 }
                )
            }
            NoteDetailScreen(
                note = note,
                buckets = listOf(Bucket("TASK", "Tasks")),
                hasAudioFile = true,
                audioPlaybackState = playbackState,
                onConfirmOrChangeBucket = {}
            )
        }

        composeTestRule.onNodeWithText("Original audio").assertIsDisplayed()
        composeTestRule.onNodeWithText("Play").assertIsDisplayed()
        composeTestRule.onNodeWithText("0:00").assertIsDisplayed()
        composeTestRule.onNodeWithText("1:05").assertIsDisplayed()
    }

    @Test
    fun noteDetail_developerActions_renderedInTopAppBarActionsSlot() {
        val note = Note(
            id = 23L,
            createdAtEpochMs = 1000L,
            audioPath = "",
            title = "Dev action test note",
            transcript = "Testing dev action slot",
            bucketKind = "NOTE",
            tierUsed = "CORE",
            stageStatus = "",
            status = NoteStatus.SORTED.name
        )
        var devClicked = false

        composeTestRule.setContent {
            NoteDetailScreen(
                note = note,
                developerActions = {
                    IconButton(
                        onClick = { devClicked = true },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Developer options" }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = null
                        )
                    }
                }
            )
        }

        val devAction = composeTestRule.onNodeWithContentDescription("Developer options")
        devAction.assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        val editBounds = composeTestRule.onNodeWithContentDescription("Edit note").fetchSemanticsNode().boundsInRoot
        val devBounds = devAction.fetchSemanticsNode().boundsInRoot
        val editCenterY = (editBounds.top + editBounds.bottom) / 2f
        val devCenterY = (devBounds.top + devBounds.bottom) / 2f
        assertTrue(
            "Expected Developer options aligned in TopAppBar with Edit note, diff=${abs(editCenterY - devCenterY)}",
            abs(editCenterY - devCenterY) <= 4f
        )

        devAction.performClick()
        assertTrue(devClicked)
    }

    @Test
    fun noteDetail_withImageAttachment_displaysImagePreviewAndShareImageOption() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val imageFile = java.io.File(context.cacheDir, "test_detail_preview.png")
        val bmp = android.graphics.Bitmap.createBitmap(64, 48, android.graphics.Bitmap.Config.ARGB_8888)
        imageFile.outputStream().use { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()

        try {
            val note = Note(
                id = 14L,
                createdAtEpochMs = 1000L,
                sourceType = NoteSourceType.IMAGE.name,
                imagePath = imageFile.absolutePath,
                title = "Whiteboard capture",
                transcript = "Call supplier on Monday",
                bucketKind = "TASK",
                tierUsed = "CORE",
                status = NoteStatus.SORTED.name
            )
            var sharedImage = false

            composeTestRule.setContent {
                NoteDetailScreen(
                    note = note,
                    buckets = listOf(Bucket("TASK", "Tasks")),
                    hasImageFile = true,
                    onShareImage = { sharedImage = true }
                )
            }

            composeTestRule.onNodeWithText("Attached image").assertIsDisplayed()
            composeTestRule.waitUntil(timeoutMillis = 5_000) {
                composeTestRule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Attached note image"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithContentDescription("Attached note image").assertIsDisplayed()
            composeTestRule.onNodeWithText("64 × 48 px • test_detail_preview.png").assertIsDisplayed()

            composeTestRule.onNodeWithContentDescription("Share note").performClick()
            composeTestRule.onNodeWithText("Share image").assertIsDisplayed().performClick()
            assertTrue("onShareImage callback should be invoked", sharedImage)
        } finally {
            imageFile.delete()
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        val l1 = a.luminance().toDouble()
        val l2 = b.luminance().toDouble()
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }
}
