// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.ai

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class FakeCapabilityChecker(
    var transcriber: CapabilityStatus = CapabilityStatus.UNAVAILABLE,
    var summarizer: CapabilityStatus = CapabilityStatus.UNAVAILABLE,
    var actions: CapabilityStatus = CapabilityStatus.UNAVAILABLE,
    var fingerprint: String = "app=1|aicore=none",
    var probeDelayMs: Long = 0L,
    var proofreader: CapabilityStatus? = null,
    var imageTranscriber: CapabilityStatus = CapabilityStatus.AVAILABLE,
    var selectedConfigLabel: String? = null
) : CapabilityChecker {
    val transcriberCalls = AtomicInteger(0)
    val imageTranscriberCalls = AtomicInteger(0)
    val summarizerCalls = AtomicInteger(0)
    val actionsCalls = AtomicInteger(0)
    val proofreaderCalls = AtomicInteger(0)
    val restoredConfigLabels = mutableListOf<String?>()
    val clearConfigCalls = AtomicInteger(0)

    override suspend fun checkTranscriber(): CapabilityStatus {
        if (probeDelayMs > 0) delay(probeDelayMs)
        transcriberCalls.incrementAndGet()
        return transcriber
    }

    override suspend fun checkImageTranscriber(): CapabilityStatus {
        if (probeDelayMs > 0) delay(probeDelayMs)
        imageTranscriberCalls.incrementAndGet()
        return imageTranscriber
    }

    override suspend fun checkSummarizer(): CapabilityStatus {
        if (probeDelayMs > 0) delay(probeDelayMs)
        summarizerCalls.incrementAndGet()
        return summarizer
    }

    override suspend fun checkActionExtractor(): CapabilityStatus {
        if (probeDelayMs > 0) delay(probeDelayMs)
        actionsCalls.incrementAndGet()
        return actions
    }

    override suspend fun checkProofreader(): CapabilityStatus {
        if (probeDelayMs > 0) delay(probeDelayMs)
        proofreaderCalls.incrementAndGet()
        return proofreader ?: summarizer
    }

    override fun versionFingerprint(): String = fingerprint

    override fun selectedModelConfigLabel(): String? = selectedConfigLabel

    override fun restoreSelectedModelConfig(label: String?) {
        restoredConfigLabels += label
        selectedConfigLabel = label
    }

    override fun clearSelectedModelConfig() {
        clearConfigCalls.incrementAndGet()
        selectedConfigLabel = null
    }
}

class CapabilityProbeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var dataStoreFile: File
    private lateinit var dataStore: DataStore<Preferences>

    @Before
    fun setUp() {
        dataStoreScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        dataStoreFile = tempFolder.newFile("test_capabilities.preferences_pb")
        dataStoreFile.delete()
        dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { dataStoreFile }
        )
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
    }

    @Test
    fun tier1NoAiPath_allCapabilitiesUnavailable_resolvesMinimalTier() = runTest {
        val checker = FakeCapabilityChecker(
            transcriber = CapabilityStatus.UNAVAILABLE,
            summarizer = CapabilityStatus.UNAVAILABLE,
            actions = CapabilityStatus.UNAVAILABLE
        )
        val probe = CapabilityProbe(checker, dataStore)

        assertEquals(CapabilityStatus.UNAVAILABLE, probe.transcriberStatus())
        assertEquals(CapabilityStatus.UNAVAILABLE, probe.summarizerStatus())
        assertEquals(CapabilityStatus.UNAVAILABLE, probe.actionExtractorStatus())
        assertEquals(Tier.MINIMAL, probe.resolveDeviceTier())
        assertEquals(1, checker.transcriberCalls.get())
        assertEquals(1, checker.summarizerCalls.get())
        assertEquals(1, checker.actionsCalls.get())
    }

    @Test
    fun summarizerAndActions_transitionFromDownloadableToAvailableWhenDownloadCompletes() = runTest {
        val checker = FakeCapabilityChecker(
            transcriber = CapabilityStatus.AVAILABLE,
            summarizer = CapabilityStatus.DOWNLOADABLE,
            actions = CapabilityStatus.DOWNLOADABLE,
            fingerprint = "app=1|aicore=100"
        )
        val probe = CapabilityProbe(checker, dataStore)

        // While downloading, status reflects DOWNLOADABLE and device tier is CORE
        assertEquals(CapabilityStatus.DOWNLOADABLE, probe.summarizerStatus())
        assertEquals(CapabilityStatus.DOWNLOADABLE, probe.actionExtractorStatus())
        assertEquals(Tier.CORE, probe.resolveDeviceTier())

        // Model finishes downloading -> transitions to AVAILABLE on next probe without manual invalidation
        checker.summarizer = CapabilityStatus.AVAILABLE
        checker.actions = CapabilityStatus.AVAILABLE

        assertEquals(CapabilityStatus.AVAILABLE, probe.summarizerStatus())
        assertEquals(CapabilityStatus.AVAILABLE, probe.actionExtractorStatus())
        assertEquals(Tier.FULL, probe.resolveDeviceTier())

        // Subsequent calls hit the terminal AVAILABLE cache without re-invoking checker
        val sumCallsAfterReady = checker.summarizerCalls.get()
        assertEquals(CapabilityStatus.AVAILABLE, probe.summarizerStatus())
        assertEquals(sumCallsAfterReady, checker.summarizerCalls.get())
    }

    @Test
    fun persistedResultsSurviveProcessDeath_andInvalidateOnAiCoreOrAppUpdate() = runTest {
        val checker1 = FakeCapabilityChecker(
            transcriber = CapabilityStatus.AVAILABLE,
            summarizer = CapabilityStatus.AVAILABLE,
            actions = CapabilityStatus.UNAVAILABLE,
            fingerprint = "app=1|aicore=200"
        )
        val probe1 = CapabilityProbe(checker1, dataStore)
        assertEquals(CapabilityStatus.AVAILABLE, probe1.transcriberStatus())
        assertEquals(CapabilityStatus.AVAILABLE, probe1.summarizerStatus())
        assertEquals(CapabilityStatus.UNAVAILABLE, probe1.actionExtractorStatus())

        // Simulate process death: create a fresh CapabilityProbe reading the same DataStore
        val checker2 = FakeCapabilityChecker(
            transcriber = CapabilityStatus.UNAVAILABLE, // should NOT be called while fingerprint matches
            summarizer = CapabilityStatus.UNAVAILABLE,
            actions = CapabilityStatus.AVAILABLE,
            fingerprint = "app=1|aicore=200"
        )
        val probe2 = CapabilityProbe(checker2, dataStore)
        assertEquals(CapabilityStatus.AVAILABLE, probe2.transcriberStatus())
        assertEquals(CapabilityStatus.AVAILABLE, probe2.summarizerStatus())
        assertEquals(CapabilityStatus.UNAVAILABLE, probe2.actionExtractorStatus())
        assertEquals("Persisted DataStore cache should be used without re-probing", 0, checker2.transcriberCalls.get())
        assertEquals(0, checker2.summarizerCalls.get())
        assertEquals(0, checker2.actionsCalls.get())

        // Now AICore updates to version 201 -> cache invalidates and re-probes
        checker2.fingerprint = "app=1|aicore=201"
        assertEquals(CapabilityStatus.UNAVAILABLE, probe2.transcriberStatus())
        assertEquals(CapabilityStatus.UNAVAILABLE, probe2.summarizerStatus())
        assertEquals(CapabilityStatus.AVAILABLE, probe2.actionExtractorStatus())
        assertEquals(1, checker2.transcriberCalls.get())
        assertEquals(1, checker2.summarizerCalls.get())
        assertEquals(1, checker2.actionsCalls.get())
    }

    @Test
    fun concurrentCoroutineAccess_isThreadSafeAndProbesOnlyOnce() = runTest {
        val checker = FakeCapabilityChecker(
            transcriber = CapabilityStatus.AVAILABLE,
            summarizer = CapabilityStatus.AVAILABLE,
            actions = CapabilityStatus.AVAILABLE,
            fingerprint = "app=1|aicore=300",
            probeDelayMs = 20L
        )
        val probe = CapabilityProbe(checker, dataStore)

        val results = (1..24).map {
            async { probe.transcriberStatus() }
        }.awaitAll()

        assertEquals(24, results.size)
        results.forEach { assertEquals(CapabilityStatus.AVAILABLE, it) }
        assertEquals(1, checker.transcriberCalls.get())
    }

    @Test
    fun downloadFoundationModel_invalidatesCacheAndTransitionsToAvailable() = runTest {
        var currentFoundationStatus = CapabilityStatus.DOWNLOADABLE
        val checker = object : CapabilityChecker {
            override suspend fun checkTranscriber(): CapabilityStatus = CapabilityStatus.AVAILABLE
            override suspend fun checkSummarizer(): CapabilityStatus = currentFoundationStatus
            override suspend fun checkActionExtractor(): CapabilityStatus = currentFoundationStatus
            override fun versionFingerprint(): String = "app=1|aicore=300"
            override suspend fun downloadFoundationModel(): Boolean {
                currentFoundationStatus = CapabilityStatus.AVAILABLE
                return true
            }
        }
        val probe = CapabilityProbe(checker, dataStore)

        assertEquals(Tier.CORE, probe.resolveDeviceTier())
        assertEquals(true, probe.downloadFoundationModel())
        assertEquals(CapabilityStatus.AVAILABLE, probe.summarizerStatus())
        assertEquals(Tier.FULL, probe.resolveDeviceTier())
    }

    @Test
    fun proofreaderStatus_cachesTerminalStatesAndReprobesDownloadableAndBusy() = runTest {
        val checker = FakeCapabilityChecker(
            transcriber = CapabilityStatus.AVAILABLE,
            summarizer = CapabilityStatus.AVAILABLE,
            actions = CapabilityStatus.AVAILABLE,
            proofreader = CapabilityStatus.DOWNLOADABLE,
            fingerprint = "app=1|aicore=400"
        )
        val probe = CapabilityProbe(checker, dataStore)

        assertEquals(CapabilityStatus.DOWNLOADABLE, probe.proofreaderStatus())
        assertEquals(1, checker.proofreaderCalls.get())

        // Transient DOWNLOADABLE re-probes on next call
        checker.proofreader = CapabilityStatus.BUSY
        assertEquals(CapabilityStatus.BUSY, probe.proofreaderStatus())
        assertEquals(2, checker.proofreaderCalls.get())

        // Transient BUSY re-probes on next call and transitions to terminal AVAILABLE
        checker.proofreader = CapabilityStatus.AVAILABLE
        assertEquals(CapabilityStatus.AVAILABLE, probe.proofreaderStatus())
        assertEquals(3, checker.proofreaderCalls.get())

        // Terminal AVAILABLE is cached without re-probing
        assertEquals(CapabilityStatus.AVAILABLE, probe.proofreaderStatus())
        assertEquals(3, checker.proofreaderCalls.get())
    }

    @Test
    fun imageTranscriberStatus_cachesTerminalStatesAndInvalidatesOnVersionChange() = runTest {
        val checker = FakeCapabilityChecker(
            imageTranscriber = CapabilityStatus.AVAILABLE,
            fingerprint = "app=1|aicore=400"
        )
        val probe = CapabilityProbe(checker, dataStore)

        assertEquals(CapabilityStatus.AVAILABLE, probe.imageTranscriberStatus())
        assertEquals(CapabilityStatus.AVAILABLE, probe.imageTranscriberStatus())
        assertEquals(1, checker.imageTranscriberCalls.get())

        checker.fingerprint = "app=1|aicore=401"
        checker.imageTranscriber = CapabilityStatus.UNAVAILABLE
        assertEquals(CapabilityStatus.UNAVAILABLE, probe.imageTranscriberStatus())
        assertEquals(2, checker.imageTranscriberCalls.get())
    }

    @Test
    fun selectedModelConfigLabel_persistedAcrossProcessDeath_andClearedOnVersionChangeOrInvalidate() = runTest {
        val checker1 = FakeCapabilityChecker(
            summarizer = CapabilityStatus.AVAILABLE,
            fingerprint = "app=1|aicore=500",
            selectedConfigLabel = "stable/full"
        )
        val probe1 = CapabilityProbe(checker1, dataStore)

        assertEquals(CapabilityStatus.AVAILABLE, probe1.summarizerStatus())
        assertEquals(1, checker1.summarizerCalls.get())

        // Fresh CapabilityProbe with same DataStore and matching fingerprint restores config label
        val checker2 = FakeCapabilityChecker(
            summarizer = CapabilityStatus.UNAVAILABLE, // should not be probed while fingerprint matches
            fingerprint = "app=1|aicore=500",
            selectedConfigLabel = null
        )
        val probe2 = CapabilityProbe(checker2, dataStore)

        assertEquals(CapabilityStatus.AVAILABLE, probe2.summarizerStatus())
        assertEquals(0, checker2.summarizerCalls.get())
        assertEquals(listOf<String?>("stable/full"), checker2.restoredConfigLabels)
        assertEquals("stable/full", checker2.selectedConfigLabel)

        // Version fingerprint change clears cached selection and re-probes
        checker2.fingerprint = "app=1|aicore=501"
        checker2.summarizer = CapabilityStatus.AVAILABLE
        val reProbedChecker = object : CapabilityChecker by checker2 {
            override suspend fun checkSummarizer(): CapabilityStatus {
                checker2.selectedConfigLabel = "stable/fast"
                return checker2.checkSummarizer()
            }
        }
        val probe3 = CapabilityProbe(reProbedChecker, dataStore)
        assertEquals(CapabilityStatus.AVAILABLE, probe3.summarizerStatus())
        assertEquals(1, checker2.clearConfigCalls.get())
        assertEquals(1, checker2.summarizerCalls.get())
        assertEquals("stable/fast", checker2.selectedConfigLabel)

        // Explicit invalidate clears selection and forces re-probe
        probe3.invalidate()
        assertEquals(2, checker2.clearConfigCalls.get())
        assertNull(checker2.selectedConfigLabel)
        assertEquals(CapabilityStatus.AVAILABLE, probe3.summarizerStatus())
        assertEquals(2, checker2.summarizerCalls.get())
    }
}
