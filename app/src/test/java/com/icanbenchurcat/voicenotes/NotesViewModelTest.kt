// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes

import com.icanbenchurcat.voicenotes.ai.AskNotesUseCase
import com.icanbenchurcat.voicenotes.ai.CapabilityStatus
import com.icanbenchurcat.voicenotes.ai.NOT_FOUND_REPLY
import com.icanbenchurcat.voicenotes.ai.NoteQuestionAnswerer
import com.icanbenchurcat.voicenotes.ai.RagAnswerResult
import com.icanbenchurcat.voicenotes.ai.RagCitation
import com.icanbenchurcat.voicenotes.ai.Tier
import com.icanbenchurcat.voicenotes.data.DefaultSearchRepository
import com.icanbenchurcat.voicenotes.data.Note
import com.icanbenchurcat.voicenotes.fixtures.InMemoryFakeNoteDao
import com.icanbenchurcat.voicenotes.ui.AskNotesUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModelTest {

    private lateinit var dao: InMemoryFakeNoteDao
    private lateinit var viewModel: NotesViewModel
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        dao = InMemoryFakeNoteDao()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun notes_initiallyObservesAllNotesInDao() = runTest {
        val note1 = Note(id = 1L, createdAtEpochMs = 1000L, audioPath = "/fake/1.m4a", title = "First note", summary = "Summary 1", transcript = "Transcript 1")
        val note2 = Note(id = 2L, createdAtEpochMs = 2000L, audioPath = "/fake/2.m4a", title = "Second note", summary = "Summary 2", transcript = "Transcript 2")
        dao.insert(note1)
        dao.insert(note2)

        viewModel = NotesViewModel(dao)

        val initialNotes = viewModel.notes.first()
        assertEquals(2, initialNotes.size)
        assertEquals("", viewModel.searchQuery.value)
    }

    @Test
    fun onSearchQueryChange_withMatchingQuery_returnsFilteredResults() = runTest {
        val note1 = Note(id = 1L, createdAtEpochMs = 1000L, audioPath = "/fake/1.m4a", title = "Buy groceries", summary = "Apples and milk", transcript = "Need groceries")
        val note2 = Note(id = 2L, createdAtEpochMs = 2000L, audioPath = "/fake/2.m4a", title = "Project ideas", summary = "Kotlin multiplatform", transcript = "Coding thoughts")
        dao.insert(note1)
        dao.insert(note2)

        viewModel = NotesViewModel(dao)

        viewModel.onSearchQueryChange("groceries")
        val results = viewModel.notes.first()
        assertEquals(1, results.size)
        assertEquals("Buy groceries", results[0].title)
    }

    @Test
    fun onSearchQueryChange_cleared_restoresAllNotes() = runTest {
        val note1 = Note(id = 1L, createdAtEpochMs = 1000L, audioPath = "/fake/1.m4a", title = "Buy groceries", summary = "Apples and milk", transcript = "Need groceries")
        val note2 = Note(id = 2L, createdAtEpochMs = 2000L, audioPath = "/fake/2.m4a", title = "Project ideas", summary = "Kotlin multiplatform", transcript = "Coding thoughts")
        dao.insert(note1)
        dao.insert(note2)

        viewModel = NotesViewModel(dao)

        viewModel.onSearchQueryChange("groceries")
        assertEquals(1, viewModel.notes.first().size)

        viewModel.onSearchQueryChange("")
        val restored = viewModel.notes.first()
        assertEquals(2, restored.size)
    }

    @Test
    fun onSearchQueryChange_noMatches_returnsEmptyList() = runTest {
        val note1 = Note(id = 1L, createdAtEpochMs = 1000L, audioPath = "/fake/1.m4a", title = "Buy groceries", summary = "Apples and milk", transcript = "Need groceries")
        dao.insert(note1)

        viewModel = NotesViewModel(dao)

        viewModel.onSearchQueryChange("dentist appointment")
        val results = viewModel.notes.first()
        assertTrue(results.isEmpty())
    }

    @Test
    fun onSearchQueryChange_malformedQuery_doesNotCrashAndHandlesSafely() = runTest {
        val note1 = Note(id = 1L, createdAtEpochMs = 1000L, audioPath = "/fake/1.m4a", title = "Buy groceries", summary = "Apples and milk", transcript = "Need groceries")
        dao.insert(note1)

        viewModel = NotesViewModel(dao)

        // Stray quotes, asterisks, punctuation
        viewModel.onSearchQueryChange("\"\"***!!!")
        val results = viewModel.notes.first()
        assertTrue(results.isEmpty())

        // Keyword query with punctuation
        viewModel.onSearchQueryChange("\"groceries\"***")
        val matchingResults = viewModel.notes.first()
        assertEquals(1, matchingResults.size)
        assertEquals("Buy groceries", matchingResults[0].title)
    }

    @Test
    fun askNotes_emitsAnsweredAndClearsWhenQueryChanges() = runTest {
        val note1 = Note(id = 42L, createdAtEpochMs = 1000L, audioPath = "/fake/42.m4a", title = "Dentist", summary = "", transcript = "Appointment Friday at 3pm")
        dao.insert(note1)
        val answerer = object : NoteQuestionAnswerer {
            override suspend fun status(): CapabilityStatus = CapabilityStatus.AVAILABLE
            override suspend fun answer(question: String, contextNotes: List<Note>): RagAnswerResult =
                RagAnswerResult.Answered(
                    answerText = "Friday at 3pm [note-42].",
                    citations = listOf(RagCitation(42L, "Dentist")),
                    retrievedNotes = contextNotes,
                    tier = Tier.FULL
                )
        }
        viewModel = NotesViewModel(
            dao = dao,
            askNotesUseCase = AskNotesUseCase(DefaultSearchRepository(dao), answerer)
        )

        viewModel.onSearchQueryChange("When is my dentist appointment?")
        viewModel.askNotes()

        val state = viewModel.askNotesState.value
        assertTrue(state is AskNotesUiState.Ready)
        val result = (state as AskNotesUiState.Ready).result as RagAnswerResult.Answered
        assertEquals(listOf(42L), result.citations.map { it.noteId })

        viewModel.onSearchQueryChange("other query")
        assertEquals(AskNotesUiState.Idle, viewModel.askNotesState.value)
    }

    @Test
    fun askNotes_emitsNotFoundWhenAnswererReportsNotFound() = runTest {
        val answerer = object : NoteQuestionAnswerer {
            override suspend fun status(): CapabilityStatus = CapabilityStatus.AVAILABLE
            override suspend fun answer(question: String, contextNotes: List<Note>): RagAnswerResult =
                RagAnswerResult.NotFound(NOT_FOUND_REPLY, contextNotes)
        }
        viewModel = NotesViewModel(
            dao = dao,
            askNotesUseCase = AskNotesUseCase(DefaultSearchRepository(dao), answerer)
        )

        viewModel.onSearchQueryChange("What is my Wi-Fi password?")
        viewModel.askNotes()

        val state = viewModel.askNotesState.value
        assertTrue(state is AskNotesUiState.Ready)
        val result = (state as AskNotesUiState.Ready).result as RagAnswerResult.NotFound
        assertEquals(NOT_FOUND_REPLY, result.message)
    }

    @Test
    fun askNotes_staysIdleWhenUnavailableForLowerTierOrBusy() = runTest {
        viewModel = NotesViewModel(dao)

        viewModel.onSearchQueryChange("Any question?")
        viewModel.askNotes()

        assertEquals(AskNotesUiState.Idle, viewModel.askNotesState.value)
    }
}
