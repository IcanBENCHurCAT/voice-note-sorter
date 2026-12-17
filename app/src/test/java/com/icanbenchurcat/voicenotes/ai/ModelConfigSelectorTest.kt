// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.ai

import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.ModelPreference
import com.google.mlkit.genai.prompt.ModelReleaseStage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeModelConfigProber(
    private val statuses: Map<String, CapabilityStatus> = emptyMap(),
    private val smokeResults: Map<String, Result<Unit>> = emptyMap()
) : ModelConfigProber {
    val statusCheckedLabels = mutableListOf<String>()
    val smokeTestedLabels = mutableListOf<String>()

    override suspend fun checkStatus(candidate: ModelConfigCandidate): CapabilityStatus {
        statusCheckedLabels += candidate.label
        return statuses[candidate.label] ?: CapabilityStatus.UNAVAILABLE
    }

    override suspend fun smokeTest(candidate: ModelConfigCandidate): Result<Unit> {
        smokeTestedLabels += candidate.label
        return smokeResults[candidate.label] ?: Result.success(Unit)
    }
}

class ModelConfigSelectorTest {

    @Test
    fun orderedCandidates_preferStableBeforePreviewAndFullBeforeFast() {
        val ordered = ModelConfigCandidate.ORDERED
        assertEquals(
            listOf("stable/full", "stable/fast", "preview/full", "preview/fast"),
            ordered.map { it.label }
        )
        assertEquals(ModelReleaseStage.STABLE, ordered[0].releaseStage)
        assertEquals(ModelPreference.FULL, ordered[0].preference)
        assertEquals(ModelReleaseStage.STABLE, ordered[1].releaseStage)
        assertEquals(ModelPreference.FAST, ordered[1].preference)
        assertEquals(ModelReleaseStage.PREVIEW, ordered[2].releaseStage)
        assertEquals(ModelPreference.FULL, ordered[2].preference)
        assertEquals(ModelReleaseStage.PREVIEW, ordered[3].releaseStage)
        assertEquals(ModelPreference.FAST, ordered[3].preference)
    }

    @Test
    fun previewFastAvailableButSmokeFails_stableFullPassesSmoke_selectsStableFull() = runTest {
        val prober = FakeModelConfigProber(
            statuses = mapOf(
                "stable/full" to CapabilityStatus.AVAILABLE,
                "stable/fast" to CapabilityStatus.UNAVAILABLE,
                "preview/full" to CapabilityStatus.UNAVAILABLE,
                "preview/fast" to CapabilityStatus.AVAILABLE
            ),
            smokeResults = mapOf(
                "stable/full" to Result.success(Unit),
                "preview/fast" to Result.failure(IllegalStateException("ErrorCode 8"))
            )
        )

        val result = ModelConfigSelector().select(prober)

        assertEquals(CapabilityStatus.AVAILABLE, result.status)
        assertEquals("stable/full", result.selectedCandidate?.label)
        assertEquals(listOf("stable/full"), prober.statusCheckedLabels)
        assertEquals(listOf("stable/full"), prober.smokeTestedLabels)
        assertTrue(result.candidateOutcomes.contains("candidate=stable/full status=AVAILABLE"))
        assertTrue(result.candidateOutcomes.contains("candidate=stable/full smoke=passed"))
        assertTrue(result.candidateOutcomes.contains("selected=stable/full"))
    }

    @Test
    fun smokeFailureFallthrough_skipsFailingCandidatesAndSelectsWorkingPreviewOrFast() = runTest {
        val prober = FakeModelConfigProber(
            statuses = mapOf(
                "stable/full" to CapabilityStatus.AVAILABLE,
                "stable/fast" to CapabilityStatus.UNAVAILABLE,
                "preview/full" to CapabilityStatus.AVAILABLE,
                "preview/fast" to CapabilityStatus.AVAILABLE
            ),
            smokeResults = mapOf(
                "stable/full" to Result.failure(GenAiException("feature not available", null, 8)),
                "preview/full" to Result.failure(GenAiException("feature not available", null, 8)),
                "preview/fast" to Result.success(Unit)
            )
        )

        val result = ModelConfigSelector().select(prober)

        assertEquals(CapabilityStatus.AVAILABLE, result.status)
        assertEquals("preview/fast", result.selectedCandidate?.label)
        assertEquals(
            listOf("stable/full", "stable/fast", "preview/full", "preview/fast"),
            prober.statusCheckedLabels
        )
        assertEquals(
            listOf("stable/full", "preview/full", "preview/fast"),
            prober.smokeTestedLabels
        )
        assertTrue(result.candidateOutcomes.contains("candidate=stable/full smoke=failed"))
        assertTrue(result.candidateOutcomes.contains("candidate=preview/full smoke=failed"))
        assertTrue(result.candidateOutcomes.contains("candidate=preview/fast smoke=passed"))
        assertTrue(result.candidateOutcomes.contains("selected=preview/fast"))
    }

    @Test
    fun allSmokeFailOrNonAvailable_fallsBackToBusyThenDownloadableThenUnavailable() = runTest {
        // 1. AVAILABLE fails smoke + another candidate is DOWNLOADABLE -> returns DOWNLOADABLE with downloadable candidate
        val downloadableProber = FakeModelConfigProber(
            statuses = mapOf(
                "stable/full" to CapabilityStatus.DOWNLOADABLE,
                "stable/fast" to CapabilityStatus.UNAVAILABLE,
                "preview/full" to CapabilityStatus.UNAVAILABLE,
                "preview/fast" to CapabilityStatus.AVAILABLE
            ),
            smokeResults = mapOf(
                "preview/fast" to Result.failure(IllegalStateException("ErrorCode 8"))
            )
        )
        val downloadableResult = ModelConfigSelector().select(downloadableProber)
        assertEquals(CapabilityStatus.DOWNLOADABLE, downloadableResult.status)
        assertEquals("stable/full", downloadableResult.selectedCandidate?.label)

        // 2. BUSY reported (either via status or CapabilityBusyException during smoke) -> returns BUSY
        val busyStatusProber = FakeModelConfigProber(
            statuses = mapOf(
                "stable/full" to CapabilityStatus.BUSY,
                "stable/fast" to CapabilityStatus.DOWNLOADABLE
            )
        )
        val busyStatusResult = ModelConfigSelector().select(busyStatusProber)
        assertEquals(CapabilityStatus.BUSY, busyStatusResult.status)
        assertEquals("stable/full", busyStatusResult.selectedCandidate?.label)

        val busySmokeProber = FakeModelConfigProber(
            statuses = mapOf(
                "stable/full" to CapabilityStatus.AVAILABLE,
                "stable/fast" to CapabilityStatus.UNAVAILABLE
            ),
            smokeResults = mapOf(
                "stable/full" to Result.failure(CapabilityBusyException())
            )
        )
        val busySmokeResult = ModelConfigSelector().select(busySmokeProber)
        assertEquals(CapabilityStatus.BUSY, busySmokeResult.status)
        assertEquals("stable/full", busySmokeResult.selectedCandidate?.label)

        // 3. All unavailable -> returns UNAVAILABLE and null selectedCandidate
        val unavailableProber = FakeModelConfigProber()
        val unavailableResult = ModelConfigSelector().select(unavailableProber)
        assertEquals(CapabilityStatus.UNAVAILABLE, unavailableResult.status)
        assertNull(unavailableResult.selectedCandidate)
        assertTrue(unavailableResult.candidateOutcomes.contains("selected=none"))
    }

    @Test
    fun mlKitClient_restoresAndClearsSelectedConfigLabel() {
        try {
            MlKitGenAiPromptClient.clearCachedSelection()
            assertNull(MlKitGenAiPromptClient.cachedSelectedConfigLabel())

            MlKitGenAiPromptClient.restoreSelectedConfig("stable/fast")
            assertEquals("stable/fast", MlKitGenAiPromptClient.cachedSelectedConfigLabel())

            // Unknown labels are ignored
            MlKitGenAiPromptClient.restoreSelectedConfig("unknown/config")
            assertEquals("stable/fast", MlKitGenAiPromptClient.cachedSelectedConfigLabel())

            MlKitGenAiPromptClient.clearCachedSelection()
            assertNull(MlKitGenAiPromptClient.cachedSelectedConfigLabel())
        } finally {
            MlKitGenAiPromptClient.clearCachedSelection()
        }
    }
}
