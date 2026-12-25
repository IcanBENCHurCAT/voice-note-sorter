// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.service

import android.content.Context
import android.content.SharedPreferences
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.icanbenchurcat.voicenotes.ai.ActionExtractor
import com.icanbenchurcat.voicenotes.ai.Bucketer
import com.icanbenchurcat.voicenotes.ai.CapabilityBusyException
import com.icanbenchurcat.voicenotes.ai.CapabilityProbe
import com.icanbenchurcat.voicenotes.ai.DeterministicTranscriptCleaner
import com.icanbenchurcat.voicenotes.ai.Embedder
import com.icanbenchurcat.voicenotes.ai.ExtractiveSummarizer
import com.icanbenchurcat.voicenotes.ai.HeuristicActionExtractor
import com.icanbenchurcat.voicenotes.ai.HeuristicBucketer
import com.icanbenchurcat.voicenotes.ai.ImageTranscriber
import com.icanbenchurcat.voicenotes.ai.MlKitOcrImageTranscriber
import com.icanbenchurcat.voicenotes.ai.NanoActionExtractor
import com.icanbenchurcat.voicenotes.ai.NanoBucketer
import com.icanbenchurcat.voicenotes.ai.NanoImageTranscriber
import com.icanbenchurcat.voicenotes.ai.NanoProofreader
import com.icanbenchurcat.voicenotes.ai.NanoSummarizer
import com.icanbenchurcat.voicenotes.ai.NanoTranscriber
import com.icanbenchurcat.voicenotes.ai.NoOpEmbedder
import com.icanbenchurcat.voicenotes.ai.NullImageTranscriber
import com.icanbenchurcat.voicenotes.ai.NullTranscriber
import com.icanbenchurcat.voicenotes.ai.PlatformTranscriber
import com.icanbenchurcat.voicenotes.ai.Proofreader
import com.icanbenchurcat.voicenotes.ai.Summarizer
import com.icanbenchurcat.voicenotes.ai.Transcriber
import com.icanbenchurcat.voicenotes.data.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Pacing and retry backoff schedule for bulk on-device AI reprocessing.
 *
 * Measured AICore quota envelope (~140 calls / 2 min before ErrorCode 9):
 * pacing consecutive notes by [pacingDelayMs] avoids saturating the rolling
 * window, and retrying [retryBackoffMs] on [CapabilityBusyException] recovers
 * transient quota hits on the same stage before demoting.
 */
data class QuotaBackoffSchedule(
    val pacingDelayMs: Long = 1_000L,
    val retryBackoffMs: List<Long> = listOf(10_000L, 30_000L, 60_000L)
)

/**
 * Live progress snapshot for a bulk reprocessing batch.
 */
data class BulkReprocessProgress(
    val total: Int,
    val completed: Int,
    val quotaHits: Int,
    val isRunning: Boolean,
    val lastNoteId: Long? = null
)

/**
 * Resumable checkpoint snapshot persisted across batch interruptions.
 */
data class BulkCheckpoint(
    val remainingNoteIds: List<Long>,
    val total: Int,
    val completed: Int,
    val quotaHits: Int,
    val lastNoteId: Long? = null
)

/**
 * Persistence contract for resumable bulk reprocessing checkpoints.
 */
interface BulkCheckpointStore {
    fun load(): BulkCheckpoint?
    fun save(checkpoint: BulkCheckpoint)
    fun clear()
}

/**
 * [SharedPreferences]-backed [BulkCheckpointStore] storing remaining note IDs
 * and progress counters so WorkManager restarts resume without losing notes.
 */
class SharedPreferencesBulkCheckpointStore(
    private val prefs: SharedPreferences
) : BulkCheckpointStore {

    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    override fun load(): BulkCheckpoint? {
        if (!prefs.getBoolean(KEY_ACTIVE, false)) return null
        val rawIds = prefs.getString(KEY_REMAINING_IDS, "").orEmpty()
        val remainingIds = if (rawIds.isBlank()) {
            emptyList()
        } else {
            rawIds.split(",").mapNotNull { it.trim().toLongOrNull() }
        }
        val total = prefs.getInt(KEY_TOTAL, remainingIds.size)
        val completed = prefs.getInt(KEY_COMPLETED, 0)
        val quotaHits = prefs.getInt(KEY_QUOTA_HITS, 0)
        val lastNoteId = if (prefs.contains(KEY_LAST_NOTE_ID)) {
            prefs.getLong(KEY_LAST_NOTE_ID, -1L).takeIf { it >= 0L }
        } else {
            null
        }
        return BulkCheckpoint(
            remainingNoteIds = remainingIds,
            total = total,
            completed = completed,
            quotaHits = quotaHits,
            lastNoteId = lastNoteId
        )
    }

    override fun save(checkpoint: BulkCheckpoint) {
        prefs.edit().apply {
            putBoolean(KEY_ACTIVE, true)
            putString(KEY_REMAINING_IDS, checkpoint.remainingNoteIds.joinToString(","))
            putInt(KEY_TOTAL, checkpoint.total)
            putInt(KEY_COMPLETED, checkpoint.completed)
            putInt(KEY_QUOTA_HITS, checkpoint.quotaHits)
            if (checkpoint.lastNoteId != null) {
                putLong(KEY_LAST_NOTE_ID, checkpoint.lastNoteId)
            } else {
                remove(KEY_LAST_NOTE_ID)
            }
            commit()
        }
    }

    override fun clear() {
        prefs.edit().clear().commit()
    }

    companion object {
        private const val PREFS_NAME = "bulk_reprocess_checkpoint"
        private const val KEY_ACTIVE = "active"
        private const val KEY_REMAINING_IDS = "remaining_note_ids"
        private const val KEY_TOTAL = "total"
        private const val KEY_COMPLETED = "completed"
        private const val KEY_QUOTA_HITS = "quota_hits"
        private const val KEY_LAST_NOTE_ID = "last_note_id"
    }
}

/**
 * Executes [block] and, on [CapabilityBusyException], retries the same stage
 * after each delay in [QuotaBackoffSchedule.retryBackoffMs] (default 10s, 30s, 60s).
 *
 * Rethrows [CapabilityBusyException] if all retries fail so the caller can
 * demote cleanly, and never swallows [CancellationException].
 */
suspend fun <T> executeWithQuotaBackoff(
    stage: String,
    schedule: QuotaBackoffSchedule = QuotaBackoffSchedule(),
    delayFn: suspend (Long) -> Unit = { delay(it) },
    onQuotaHit: (stage: String, attempt: Int, delayMs: Long) -> Unit = { _, _, _ -> },
    block: suspend () -> T
): T {
    var lastBusy: CapabilityBusyException = try {
        return block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: CapabilityBusyException) {
        e
    }

    for ((index, delayMs) in schedule.retryBackoffMs.withIndex()) {
        val attempt = index + 1
        onQuotaHit(stage, attempt, delayMs)
        delayFn(delayMs)
        try {
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: CapabilityBusyException) {
            lastBusy = e
        }
    }
    throw lastBusy
}

/**
 * Coordinates sequential, quota-paced bulk reprocessing of notes with
 * resumable checkpointing.
 */
object BulkReprocessCoordinator {
    const val WORK_NAME = "bulk_reprocess_notes"

    suspend fun runBatch(
        noteIds: List<Long>,
        schedule: QuotaBackoffSchedule = QuotaBackoffSchedule(),
        checkpointStore: BulkCheckpointStore? = null,
        delayFn: suspend (Long) -> Unit = { delay(it) },
        onProgress: suspend (BulkReprocessProgress) -> Unit = {},
        processNote: suspend (
            noteId: Long,
            schedule: QuotaBackoffSchedule,
            onQuotaHit: (stage: String, attempt: Int, delayMs: Long) -> Unit
        ) -> Unit
    ): BulkReprocessProgress {
        val saved = checkpointStore?.load()
        val remaining: MutableList<Long>
        val total: Int
        var completed: Int
        var quotaHits: Int
        var lastNoteId: Long?

        if (saved != null) {
            remaining = saved.remainingNoteIds.toMutableList()
            total = saved.total
            completed = saved.completed
            quotaHits = saved.quotaHits
            lastNoteId = saved.lastNoteId
        } else {
            remaining = noteIds.toMutableList()
            total = remaining.size
            completed = 0
            quotaHits = 0
            lastNoteId = null
            if (remaining.isNotEmpty()) {
                checkpointStore?.save(
                    BulkCheckpoint(
                        remainingNoteIds = remaining.toList(),
                        total = total,
                        completed = completed,
                        quotaHits = quotaHits,
                        lastNoteId = lastNoteId
                    )
                )
            }
        }

        if (remaining.isEmpty()) {
            checkpointStore?.clear()
            val finished = BulkReprocessProgress(
                total = total,
                completed = completed,
                quotaHits = quotaHits,
                isRunning = false,
                lastNoteId = lastNoteId
            )
            onProgress(finished)
            return finished
        }

        onProgress(
            BulkReprocessProgress(
                total = total,
                completed = completed,
                quotaHits = quotaHits,
                isRunning = true,
                lastNoteId = lastNoteId
            )
        )

        while (remaining.isNotEmpty()) {
            val currentNoteId = remaining.first()
            processNote(currentNoteId, schedule) { _, _, _ ->
                quotaHits += 1
            }
            remaining.removeAt(0)
            completed += 1
            lastNoteId = currentNoteId
            val hasMore = remaining.isNotEmpty()
            if (hasMore) {
                checkpointStore?.save(
                    BulkCheckpoint(
                        remainingNoteIds = remaining.toList(),
                        total = total,
                        completed = completed,
                        quotaHits = quotaHits,
                        lastNoteId = lastNoteId
                    )
                )
            } else {
                checkpointStore?.clear()
            }
            onProgress(
                BulkReprocessProgress(
                    total = total,
                    completed = completed,
                    quotaHits = quotaHits,
                    isRunning = hasMore,
                    lastNoteId = lastNoteId
                )
            )
            if (hasMore && schedule.pacingDelayMs > 0L) {
                delayFn(schedule.pacingDelayMs)
            }
        }

        return BulkReprocessProgress(
            total = total,
            completed = completed,
            quotaHits = quotaHits,
            isRunning = false,
            lastNoteId = lastNoteId
        )
    }

    fun progressFromWorkInfos(workInfos: List<WorkInfo>): BulkReprocessProgress? {
        val active = workInfos.firstOrNull { !it.state.isFinished } ?: return null
        val data = active.progress
        val total = data.getInt(BulkReprocessWorker.KEY_TOTAL, 0)
        val completed = data.getInt(BulkReprocessWorker.KEY_COMPLETED, 0)
        val quotaHits = data.getInt(BulkReprocessWorker.KEY_QUOTA_HITS, 0)
        val lastNoteId = data.getLong(BulkReprocessWorker.KEY_LAST_NOTE_ID, -1L).takeIf { it >= 0L }
        return BulkReprocessProgress(
            total = total,
            completed = completed,
            quotaHits = quotaHits,
            isRunning = true,
            lastNoteId = lastNoteId
        )
    }
}

/**
 * WorkManager worker that re-sorts all persisted notes sequentially using
 * [BulkReprocessCoordinator] with quota pacing, backoff, and checkpointing.
 */
class BulkReprocessWorker(
    context: Context,
    params: WorkerParameters,
    private val capabilityProbe: CapabilityProbe,
    private val transcriber: Transcriber,
    private val platformTranscriber: Transcriber,
    private val nullTranscriber: Transcriber,
    private val summarizer: Summarizer,
    private val extractor: ActionExtractor,
    private val bucketer: Bucketer,
    private val fallbackSummarizer: Summarizer = ExtractiveSummarizer(),
    private val fallbackExtractor: ActionExtractor = HeuristicActionExtractor(),
    private val fallbackBucketer: Bucketer = HeuristicBucketer(),
    private val proofreader: Proofreader? = null,
    private val fallbackProofreader: Proofreader = DeterministicTranscriptCleaner(),
    private val embedder: Embedder = NoOpEmbedder(),
    private val imageTranscriber: ImageTranscriber = NanoImageTranscriber(context),
    private val fallbackImageTranscriber: ImageTranscriber = MlKitOcrImageTranscriber(context),
    private val nullImageTranscriber: ImageTranscriber = NullImageTranscriber,
    private val schedule: QuotaBackoffSchedule = QuotaBackoffSchedule()
) : CoroutineWorker(context, params) {

    // Primary constructor for WorkManager
    constructor(context: Context, params: WorkerParameters) : this(
        context = context,
        params = params,
        capabilityProbe = SortingWorker.capabilityProbeOverride ?: CapabilityProbe.get(context),
        transcriber = SortingWorker.transcriberOverride ?: NanoTranscriber(context),
        platformTranscriber = SortingWorker.transcriberOverride ?: PlatformTranscriber(context),
        nullTranscriber = NullTranscriber,
        summarizer = NanoSummarizer(),
        extractor = NanoActionExtractor(),
        bucketer = NanoBucketer(),
        fallbackSummarizer = ExtractiveSummarizer(),
        fallbackExtractor = HeuristicActionExtractor(),
        fallbackBucketer = HeuristicBucketer(),
        proofreader = SortingWorker.proofreaderOverride ?: NanoProofreader(),
        fallbackProofreader = DeterministicTranscriptCleaner(),
        embedder = SortingWorker.embedderOverride ?: NoOpEmbedder(),
        imageTranscriber = SortingWorker.imageTranscriberOverride ?: NanoImageTranscriber(context),
        fallbackImageTranscriber = SortingWorker.imageTranscriberOverride ?: MlKitOcrImageTranscriber(context),
        nullImageTranscriber = NullImageTranscriber,
        schedule = QuotaBackoffSchedule()
    )

    override suspend fun doWork(): Result {
        val dao = AppDatabase.get(applicationContext).noteDao()
        val checkpointStore = SharedPreferencesBulkCheckpointStore(applicationContext)
        val noteIds = checkpointStore.load()?.remainingNoteIds ?: dao.allNoteIds()

        BulkReprocessCoordinator.runBatch(
            noteIds = noteIds,
            schedule = schedule,
            checkpointStore = checkpointStore,
            onProgress = { progress ->
                setProgress(
                    workDataOf(
                        KEY_TOTAL to progress.total,
                        KEY_COMPLETED to progress.completed,
                        KEY_QUOTA_HITS to progress.quotaHits,
                        KEY_IS_RUNNING to progress.isRunning,
                        KEY_LAST_NOTE_ID to (progress.lastNoteId ?: -1L)
                    )
                )
            },
            processNote = { noteId, activeSchedule, onQuotaHit ->
                val note = dao.byId(noteId) ?: return@runBatch
                SortingWorker.executePipeline(
                    note = note,
                    capabilityProbe = capabilityProbe,
                    transcriber = transcriber,
                    platformTranscriber = platformTranscriber,
                    nullTranscriber = nullTranscriber,
                    summarizer = summarizer,
                    extractor = extractor,
                    bucketer = bucketer,
                    fallbackSummarizer = fallbackSummarizer,
                    fallbackExtractor = fallbackExtractor,
                    fallbackBucketer = fallbackBucketer,
                    dao = dao,
                    proofreader = proofreader,
                    fallbackProofreader = fallbackProofreader,
                    embedder = embedder,
                    imageTranscriber = imageTranscriber,
                    fallbackImageTranscriber = fallbackImageTranscriber,
                    nullImageTranscriber = nullImageTranscriber,
                    quotaBackoffSchedule = activeSchedule,
                    onQuotaHit = onQuotaHit
                )
            }
        )

        return Result.success()
    }

    companion object {
        const val KEY_TOTAL = "total"
        const val KEY_COMPLETED = "completed"
        const val KEY_QUOTA_HITS = "quotaHits"
        const val KEY_IS_RUNNING = "isRunning"
        const val KEY_LAST_NOTE_ID = "lastNoteId"

        fun enqueue(context: Context): Operation {
            val request = OneTimeWorkRequestBuilder<BulkReprocessWorker>().build()
            return WorkManager.getInstance(context).enqueueUniqueWork(
                BulkReprocessCoordinator.WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun resumeIfPending(context: Context): Operation? {
            val store = SharedPreferencesBulkCheckpointStore(context)
            val saved = store.load() ?: return null
            if (saved.remainingNoteIds.isEmpty()) {
                store.clear()
                return null
            }
            return enqueue(context)
        }

        fun cancel(context: Context): Operation {
            SharedPreferencesBulkCheckpointStore(context).clear()
            return WorkManager.getInstance(context)
                .cancelUniqueWork(BulkReprocessCoordinator.WORK_NAME)
        }
    }
}
