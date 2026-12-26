// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.service

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.icanbenchurcat.voicenotes.ai.BucketAssignment
import com.icanbenchurcat.voicenotes.ai.Bucketer
import com.icanbenchurcat.voicenotes.ai.CapabilityBusyException
import com.icanbenchurcat.voicenotes.ai.CapabilityProbe
import com.icanbenchurcat.voicenotes.ai.CapabilityStatus
import com.icanbenchurcat.voicenotes.ai.ExtractiveSummarizer
import com.icanbenchurcat.voicenotes.ai.FakeCapabilityChecker
import com.icanbenchurcat.voicenotes.ai.HeuristicActionExtractor
import com.icanbenchurcat.voicenotes.ai.HeuristicBucketer
import com.icanbenchurcat.voicenotes.ai.NullTranscriber
import com.icanbenchurcat.voicenotes.ai.Summarizer
import com.icanbenchurcat.voicenotes.ai.Tier
import com.icanbenchurcat.voicenotes.ai.TitleSummary
import com.icanbenchurcat.voicenotes.ai.Transcript
import com.icanbenchurcat.voicenotes.data.Note
import com.icanbenchurcat.voicenotes.data.NoteStatus
import com.icanbenchurcat.voicenotes.fixtures.FakeActionExtractor
import com.icanbenchurcat.voicenotes.fixtures.FakeBucketer
import com.icanbenchurcat.voicenotes.fixtures.FakeSummarizer
import com.icanbenchurcat.voicenotes.fixtures.FakeTranscriber
import com.icanbenchurcat.voicenotes.fixtures.InMemoryFakeNoteDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BulkQuotaPacingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>

    @Before
    fun setUp() {
        dataStoreScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val file = tempFolder.newFile("bulk_quota_test.preferences_pb").also { it.delete() }
        dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { file }
        )
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
    }

    private class InMemoryBulkCheckpointStore : BulkCheckpointStore {
        var saved: BulkCheckpoint? = null
        var saveCount = 0
        var clearCount = 0

        override fun load(): BulkCheckpoint? = saved

        override fun save(checkpoint: BulkCheckpoint) {
            saved = checkpoint
            saveCount++
        }

        override fun clear() {
            saved = null
            clearCount++
        }
    }

    @Test
    fun executeWithQuotaBackoff_recoversOnFirstSecondAndThirdRetryWithExactSchedule() = runTest {
        val schedule = QuotaBackoffSchedule()
        assertEquals(1_000L, schedule.pacingDelayMs)
        assertEquals(listOf(10_000L, 30_000L, 60_000L), schedule.retryBackoffMs)

        // Recover on 1st retry (10s)
        val delays1 = mutableListOf<Long>()
        val hits1 = mutableListOf<Triple<String, Int, Long>>()
        var attempts1 = 0
        val res1 = executeWithQuotaBackoff(
            stage = "summarize",
            schedule = schedule,
            delayFn = { delays1 += it },
            onQuotaHit = { stage, attempt, delayMs -> hits1 += Triple(stage, attempt, delayMs) }
        ) {
            attempts1++
            if (attempts1 == 1) throw CapabilityBusyException()
            "ok-1"
        }
        assertEquals("ok-1", res1)
        assertEquals(2, attempts1)
        assertEquals(listOf(10_000L), delays1)
        assertEquals(listOf(Triple("summarize", 1, 10_000L)), hits1)

        // Recover on 2nd retry (10s -> 30s)
        val delays2 = mutableListOf<Long>()
        val hits2 = mutableListOf<Triple<String, Int, Long>>()
        var attempts2 = 0
        val res2 = executeWithQuotaBackoff(
            stage = "extract",
            schedule = schedule,
            delayFn = { delays2 += it },
            onQuotaHit = { stage, attempt, delayMs -> hits2 += Triple(stage, attempt, delayMs) }
        ) {
            attempts2++
            if (attempts2 <= 2) throw CapabilityBusyException()
            "ok-2"
        }
        assertEquals("ok-2", res2)
        assertEquals(3, attempts2)
        assertEquals(listOf(10_000L, 30_000L), delays2)
        assertEquals(
            listOf(Triple("extract", 1, 10_000L), Triple("extract", 2, 30_000L)),
            hits2
        )

        // Recover on 3rd retry (10s -> 30s -> 60s)
        val delays3 = mutableListOf<Long>()
        val hits3 = mutableListOf<Triple<String, Int, Long>>()
        var attempts3 = 0
        val res3 = executeWithQuotaBackoff(
            stage = "assign",
            schedule = schedule,
            delayFn = { delays3 += it },
            onQuotaHit = { stage, attempt, delayMs -> hits3 += Triple(stage, attempt, delayMs) }
        ) {
            attempts3++
            if (attempts3 <= 3) throw CapabilityBusyException()
            "ok-3"
        }
        assertEquals("ok-3", res3)
        assertEquals(4, attempts3)
        assertEquals(listOf(10_000L, 30_000L, 60_000L), delays3)
        assertEquals(
            listOf(
                Triple("assign", 1, 10_000L),
                Triple("assign", 2, 30_000L),
                Triple("assign", 3, 60_000L)
            ),
            hits3
        )
    }

    @Test
    fun executeWithQuotaBackoff_rethrowsAfterExhaustedRetries_andNeverSwallowsCancellation() = runTest {
        val delays = mutableListOf<Long>()
        var attempts = 0
        try {
            executeWithQuotaBackoff(
                stage = "proofread",
                schedule = QuotaBackoffSchedule(),
                delayFn = { delays += it },
                onQuotaHit = { _, _, _ -> }
            ) {
                attempts++
                throw CapabilityBusyException()
            }
            fail("Expected CapabilityBusyException after 3 exhausted retries")
        } catch (_: CapabilityBusyException) {
            // Expected
        }
        assertEquals(4, attempts)
        assertEquals(listOf(10_000L, 30_000L, 60_000L), delays)

        try {
            executeWithQuotaBackoff(
                stage = "proofread",
                schedule = QuotaBackoffSchedule(),
                delayFn = { fail("Should not delay on CancellationException") },
                onQuotaHit = { _, _, _ -> }
            ) {
                throw CancellationException("cancelled")
            }
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected
        }
    }

    @Test
    fun executePipeline_exhaustedRetriesDemotesCleanlyToFallbackTier() = runTest {
        val dao = InMemoryFakeNoteDao()
        val noteId = dao.insert(
            Note(id = 1L, createdAtEpochMs = 1_700_000_000_000L, audioPath = "/tmp/sample.m4a")
        )
        val probe = CapabilityProbe(
            FakeCapabilityChecker(
                transcriber = CapabilityStatus.AVAILABLE,
                summarizer = CapabilityStatus.AVAILABLE,
                actions = CapabilityStatus.AVAILABLE
            ),
            dataStore
        )
        val alwaysBusySummarizer = FakeSummarizer(exception = CapabilityBusyException())
        val fallbackSummarizer = ExtractiveSummarizer()
        val delays = mutableListOf<Long>()
        val hits = mutableListOf<Triple<String, Int, Long>>()

        val outcome = SortingWorker.executePipeline(
            note = dao.byId(noteId)!!,
            capabilityProbe = probe,
            transcriber = FakeTranscriber(result = Transcript("Remind me to call Sam tomorrow.", Tier.FULL)),
            platformTranscriber = FakeTranscriber(),
            nullTranscriber = NullTranscriber,
            summarizer = alwaysBusySummarizer,
            extractor = HeuristicActionExtractor(),
            bucketer = HeuristicBucketer(),
            fallbackSummarizer = fallbackSummarizer,
            dao = dao,
            quotaBackoffSchedule = QuotaBackoffSchedule(),
            delayFn = { delays += it },
            onQuotaHit = { stage, attempt, delayMs -> hits += Triple(stage, attempt, delayMs) }
        )

        assertEquals(4, alwaysBusySummarizer.calls)
        assertEquals(listOf(10_000L, 30_000L, 60_000L), delays)
        assertEquals(
            listOf(
                Triple("summarize", 1, 10_000L),
                Triple("summarize", 2, 30_000L),
                Triple("summarize", 3, 60_000L)
            ),
            hits
        )
        assertTrue(outcome.updatedNote.stageStatus.contains("summarize:BUSY"))
        assertTrue(outcome.updatedNote.stageStatus.contains("summarize_fallback:OK"))
        assertEquals("CORE", outcome.updatedNote.tierUsed)
        assertEquals(NoteStatus.NEEDS_REVIEW.name, outcome.updatedNote.status)
    }

    @Test
    fun singleNoteExecutePipeline_withDefaultNullSchedule_hasZeroDelaysAndImmediateDemotion() = runTest {
        val dao = InMemoryFakeNoteDao()
        val noteId = dao.insert(
            Note(id = 1L, createdAtEpochMs = 1_700_000_000_000L, audioPath = "/tmp/sample.m4a")
        )
        val probe = CapabilityProbe(
            FakeCapabilityChecker(
                transcriber = CapabilityStatus.AVAILABLE,
                summarizer = CapabilityStatus.AVAILABLE,
                actions = CapabilityStatus.AVAILABLE
            ),
            dataStore
        )
        val busySummarizer = FakeSummarizer(exception = CapabilityBusyException())
        val delays = mutableListOf<Long>()
        val hits = mutableListOf<String>()

        val outcome = SortingWorker.executePipeline(
            note = dao.byId(noteId)!!,
            capabilityProbe = probe,
            transcriber = FakeTranscriber(result = Transcript("Remind me to call Sam tomorrow.", Tier.FULL)),
            platformTranscriber = FakeTranscriber(),
            nullTranscriber = NullTranscriber,
            summarizer = busySummarizer,
            extractor = HeuristicActionExtractor(),
            bucketer = HeuristicBucketer(),
            fallbackSummarizer = ExtractiveSummarizer(),
            dao = dao,
            delayFn = { delays += it },
            onQuotaHit = { stage, _, _ -> hits += stage }
        )

        assertEquals(1, busySummarizer.calls)
        assertTrue(delays.isEmpty())
        assertTrue(hits.isEmpty())
        assertTrue(outcome.updatedNote.stageStatus.contains("summarize:BUSY"))
        assertTrue(outcome.updatedNote.stageStatus.contains("summarize_fallback:OK"))
        assertEquals("CORE", outcome.updatedNote.tierUsed)
    }

    @Test
    fun ninetyNoteBulkRun_recoversAllFiveQuotaHitsOnFirst10sRetry_with89PacingDelays() = runTest {
        val dao = InMemoryFakeNoteDao()
        val noteIds = (1L..90L).map { id ->
            dao.insert(
                Note(
                    id = id,
                    createdAtEpochMs = 1_700_000_000_000L + id,
                    audioPath = "/tmp/note_$id.m4a"
                )
            )
        }
        val probe = CapabilityProbe(
            FakeCapabilityChecker(
                transcriber = CapabilityStatus.AVAILABLE,
                summarizer = CapabilityStatus.AVAILABLE,
                actions = CapabilityStatus.AVAILABLE
            ),
            dataStore
        )

        val quotaHitNoteIndices = setOf(10, 27, 45, 63, 81)
        var currentIndex = 0
        var noteFailedOnceForCurrentNote = false
        val checkpointStore = InMemoryBulkCheckpointStore()
        val recordedDelays = mutableListOf<Long>()
        val progressUpdates = mutableListOf<BulkReprocessProgress>()

        val flakeyNanoSummarizer = object : Summarizer {
            override suspend fun status(): CapabilityStatus = CapabilityStatus.AVAILABLE
            override suspend fun summarize(transcript: String): TitleSummary {
                if (currentIndex in quotaHitNoteIndices && !noteFailedOnceForCurrentNote) {
                    noteFailedOnceForCurrentNote = true
                    throw CapabilityBusyException()
                }
                return TitleSummary("Title $currentIndex", "Summary $currentIndex")
            }
        }

        val finalProgress = BulkReprocessCoordinator.runBatch(
            noteIds = noteIds,
            schedule = QuotaBackoffSchedule(),
            checkpointStore = checkpointStore,
            delayFn = { recordedDelays += it },
            onProgress = { progressUpdates += it },
            processNote = { noteId, schedule, onQuotaHit ->
                noteFailedOnceForCurrentNote = false
                currentIndex = noteId.toInt()
                SortingWorker.executePipeline(
                    note = dao.byId(noteId)!!,
                    capabilityProbe = probe,
                    transcriber = FakeTranscriber(result = Transcript("Note $noteId transcript", Tier.FULL)),
                    platformTranscriber = FakeTranscriber(),
                    nullTranscriber = NullTranscriber,
                    summarizer = flakeyNanoSummarizer,
                    extractor = FakeActionExtractor(),
                    bucketer = FakeBucketer(BucketAssignment("TASK", listOf("work"), Tier.FULL)),
                    fallbackSummarizer = ExtractiveSummarizer(),
                    fallbackExtractor = HeuristicActionExtractor(),
                    fallbackBucketer = HeuristicBucketer(),
                    dao = dao,
                    quotaBackoffSchedule = schedule,
                    delayFn = { recordedDelays += it },
                    onQuotaHit = onQuotaHit
                )
            }
        )

        assertEquals(90, finalProgress.total)
        assertEquals(90, finalProgress.completed)
        assertEquals(5, finalProgress.quotaHits)
        assertEquals(false, finalProgress.isRunning)
        assertEquals(90L, finalProgress.lastNoteId)
        assertNull(checkpointStore.load())
        assertEquals(1, checkpointStore.clearCount)

        // Exact delay breakdown: 89 pacing intervals of 1_000ms + 5 first-retry backoffs of 10_000ms
        assertEquals(89, recordedDelays.count { it == 1_000L })
        assertEquals(5, recordedDelays.count { it == 10_000L })
        assertEquals(94, recordedDelays.size)

        // Every single note finished on FULL tier without demotion or lost notes
        noteIds.forEach { id ->
            val saved = dao.byId(id)!!
            assertEquals("Title $id", saved.title)
            assertEquals("FULL", saved.tierUsed)
            assertEquals(NoteStatus.SORTED.name, saved.status)
        }
        assertEquals(false, progressUpdates.last().isRunning)
    }

    @Test
    fun interruptedBulkBatch_resumesFromCheckpointWithoutSkippingOrLosingNotes() = runTest {
        val noteIds = listOf(101L, 102L, 103L, 104L, 105L)
        val checkpointStore = InMemoryBulkCheckpointStore()
        val processedFirstPass = mutableListOf<Long>()

        try {
            BulkReprocessCoordinator.runBatch(
                noteIds = noteIds,
                schedule = QuotaBackoffSchedule(pacingDelayMs = 1_000L),
                checkpointStore = checkpointStore,
                delayFn = {},
                processNote = { noteId, _, _ ->
                    if (noteId == 103L) {
                        throw CancellationException("Simulated worker interruption")
                    }
                    processedFirstPass += noteId
                }
            )
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected interruption mid-batch
        }

        assertEquals(listOf(101L, 102L), processedFirstPass)
        val savedCheckpoint = checkpointStore.load()
        assertEquals(listOf(103L, 104L, 105L), savedCheckpoint?.remainingNoteIds)
        assertEquals(5, savedCheckpoint?.total)
        assertEquals(2, savedCheckpoint?.completed)
        assertEquals(102L, savedCheckpoint?.lastNoteId)

        // Resume with the same checkpoint store
        val processedSecondPass = mutableListOf<Long>()
        val resumeDelays = mutableListOf<Long>()
        val resumedProgress = BulkReprocessCoordinator.runBatch(
            noteIds = noteIds,
            schedule = QuotaBackoffSchedule(pacingDelayMs = 1_000L),
            checkpointStore = checkpointStore,
            delayFn = { resumeDelays += it },
            processNote = { noteId, _, _ ->
                processedSecondPass += noteId
            }
        )

        assertEquals(listOf(103L, 104L, 105L), processedSecondPass)
        assertEquals(listOf(1_000L, 1_000L), resumeDelays)
        assertEquals(5, resumedProgress.total)
        assertEquals(5, resumedProgress.completed)
        assertEquals(false, resumedProgress.isRunning)
        assertEquals(105L, resumedProgress.lastNoteId)
        assertNull(checkpointStore.load())

        val allProcessed = processedFirstPass + processedSecondPass
        assertEquals(noteIds, allProcessed)
    }
}
