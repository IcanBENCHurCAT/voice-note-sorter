// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Insert suspend fun insert(note: Note): Long
    @Update suspend fun update(note: Note)
    @Delete suspend fun delete(note: Note)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNoteById(id: Long)

    @Query("SELECT audioPath FROM notes")
    suspend fun allAudioPaths(): List<String>

    @Query("SELECT imagePath FROM notes WHERE imagePath != ''")
    suspend fun allImagePaths(): List<String>

    @Query("SELECT * FROM notes WHERE audioPath != '' AND createdAtEpochMs < :cutoffEpochMs")
    suspend fun findNotesWithAudioOlderThan(cutoffEpochMs: Long): List<Note>

    @Query("UPDATE notes SET audioPath = '' WHERE id = :id")
    suspend fun clearAudioPath(id: Long)

    @Query("UPDATE notes SET title = :title, transcript = :transcript WHERE id = :noteId")
    suspend fun updateTitleAndTranscript(noteId: Long, title: String, transcript: String)

    @Query("SELECT * FROM notes ORDER BY createdAtEpochMs DESC")
    fun observeAll(): Flow<List<Note>>

    @Query("SELECT * FROM notes WHERE bucketKind = :kind ORDER BY createdAtEpochMs DESC")
    fun observeByBucket(kind: String): Flow<List<Note>>

    @Query("SELECT * FROM notes WHERE status = :status ORDER BY createdAtEpochMs DESC")
    fun observeByStatus(status: String): Flow<List<Note>>

    @Query("UPDATE notes SET bucketKind = :bucketKind, status = :status WHERE id = :noteId")
    suspend fun confirmOrChangeBucket(
        noteId: Long,
        bucketKind: String,
        status: String = "SORTED"
    )

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun byId(id: Long): Note?

    @Query("SELECT id FROM notes ORDER BY createdAtEpochMs DESC")
    suspend fun allNoteIds(): List<Long>

    @Query(
        "SELECT notes.* FROM notes JOIN notes_fts ON notes.id = notes_fts.rowid " +
            "WHERE notes_fts MATCH :query ORDER BY notes.createdAtEpochMs DESC"
    )
    fun search(query: String): Flow<List<Note>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertActions(items: List<ActionItem>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAction(item: ActionItem): Long

    @Query("UPDATE action_items SET text = :text, dueAtEpochMs = :dueAtEpochMs WHERE id = :id")
    suspend fun updateAction(id: Long, text: String, dueAtEpochMs: Long?)

    @Query("DELETE FROM action_items WHERE id = :id")
    suspend fun deleteActionById(id: Long)

    @Query("SELECT * FROM action_items WHERE id = :id LIMIT 1")
    suspend fun actionById(id: Long): ActionItem?

    @Query("DELETE FROM action_items WHERE noteId = :noteId")
    suspend fun deleteActionsForNote(noteId: Long)

    @Query("DELETE FROM action_items")
    suspend fun deleteAllActions()

    @Query("SELECT * FROM action_items WHERE noteId = :noteId ORDER BY id ASC")
    fun observeActionsFor(noteId: Long): Flow<List<ActionItem>>

    @Query("SELECT * FROM action_items WHERE noteId = :noteId ORDER BY id ASC")
    suspend fun actionsFor(noteId: Long): List<ActionItem>

    @Query("SELECT * FROM action_items WHERE done = 0 AND approved = 1 AND noteId != :excludeNoteId ORDER BY id ASC")
    suspend fun openActionsExcludingNote(excludeNoteId: Long): List<ActionItem>

    @Query(
        """
        SELECT action_items.id, action_items.noteId, action_items.text, action_items.dueAtEpochMs,
               action_items.done, COALESCE(notes.title, '') AS noteTitle, action_items.person,
               action_items.approved
        FROM action_items
        LEFT JOIN notes ON action_items.noteId = notes.id
        WHERE action_items.approved = 1
        ORDER BY action_items.done ASC, action_items.id DESC
        """
    )
    fun observeAllActions(): Flow<List<ActionItemWithNote>>

    @Query(
        """
        SELECT action_items.id, action_items.noteId, action_items.text, action_items.dueAtEpochMs,
               action_items.done, COALESCE(notes.title, '') AS noteTitle, action_items.person,
               action_items.approved
        FROM action_items
        LEFT JOIN notes ON action_items.noteId = notes.id
        WHERE action_items.approved = 0
        ORDER BY action_items.id ASC
        """
    )
    fun observePendingActions(): Flow<List<ActionItemWithNote>>

    @Query("UPDATE action_items SET approved = 1 WHERE id = :id")
    suspend fun approveAction(id: Long)

    @Query("UPDATE action_items SET approved = 1 WHERE noteId = :noteId AND approved = 0")
    suspend fun approveAllActionsForNote(noteId: Long)

    @Query("DELETE FROM action_items WHERE noteId = :noteId AND approved = 0")
    suspend fun dismissAllPendingActionsForNote(noteId: Long)

    @Query("UPDATE action_items SET done = :done WHERE id = :id")
    suspend fun updateActionDone(id: Long, done: Boolean)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBucket(bucket: Bucket): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBuckets(buckets: List<Bucket>)

    @Query("SELECT * FROM buckets ORDER BY kind ASC")
    fun observeAllBuckets(): Flow<List<Bucket>>

    @Query("SELECT * FROM buckets ORDER BY kind ASC")
    suspend fun allBuckets(): List<Bucket>

    @Query("SELECT * FROM buckets WHERE kind = :kind LIMIT 1")
    suspend fun bucketByKind(kind: String): Bucket?

    @Query("UPDATE buckets SET name = :newName WHERE kind = :kind")
    suspend fun renameBucket(kind: String, newName: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTags(tags: List<Tag>)

    @Query("SELECT * FROM tags ORDER BY name ASC")
    fun observeAllTags(): Flow<List<Tag>>

    @Query("SELECT * FROM tags ORDER BY name ASC")
    suspend fun allTags(): List<Tag>

    @Query("SELECT * FROM note_tags")
    fun observeAllNoteTags(): Flow<List<NoteTag>>

    @Query("DELETE FROM tags")
    suspend fun deleteAllTags()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNoteTags(noteTags: List<NoteTag>)

    @Query("DELETE FROM note_tags WHERE noteId = :noteId")
    suspend fun deleteNoteTagsForNote(noteId: Long)

    @Query("DELETE FROM note_tags")
    suspend fun deleteAllNoteTags()

    @Query("SELECT tagName FROM note_tags WHERE noteId = :noteId ORDER BY tagName ASC")
    fun observeTagsFor(noteId: Long): Flow<List<String>>

    @Query("SELECT tagName FROM note_tags WHERE noteId = :noteId ORDER BY tagName ASC")
    suspend fun tagsFor(noteId: Long): List<String>

    /**
     * Atomically replaces all tags associated with [noteId] with normalized, distinct [tags].
     */
    @Transaction
    suspend fun replaceTagsForNote(noteId: Long, tags: List<String>) {
        val normalized = tags
            .map { it.trim().removePrefix("#").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
        deleteNoteTagsForNote(noteId)
        if (normalized.isNotEmpty()) {
            insertTags(normalized.map { Tag(it) })
            insertNoteTags(normalized.map { NoteTag(noteId = noteId, tagName = it) })
        }
    }

    @Query(
        "SELECT notes.* FROM notes JOIN note_tags ON notes.id = note_tags.noteId " +
            "WHERE note_tags.tagName = :tagName ORDER BY notes.createdAtEpochMs DESC"
    )
    fun observeByTag(tagName: String): Flow<List<Note>>

    @Query("DELETE FROM notes")
    suspend fun deleteAllNoteRows()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmbedding(embedding: NoteEmbedding)

    @Query("SELECT * FROM note_embeddings WHERE noteId = :noteId LIMIT 1")
    suspend fun embeddingForNote(noteId: Long): NoteEmbedding?

    @Query("SELECT * FROM note_embeddings WHERE modelId = :modelId")
    suspend fun embeddingsForModel(modelId: String): List<NoteEmbedding>

    @Query("SELECT * FROM note_embeddings WHERE modelId = :modelId")
    fun observeEmbeddingsForModel(modelId: String): Flow<List<NoteEmbedding>>

    @Query("DELETE FROM note_embeddings WHERE noteId = :noteId")
    suspend fun deleteEmbeddingForNote(noteId: Long)

    @Query("DELETE FROM note_embeddings")
    suspend fun deleteAllEmbeddings()

    /**
     * Atomically deletes a note and all associated rows (action items, note tags,
     * embeddings, and FTS sync).
     */
    @Transaction
    suspend fun deleteNoteCascade(noteId: Long) {
        deleteActionsForNote(noteId)
        deleteNoteTagsForNote(noteId)
        deleteEmbeddingForNote(noteId)
        deleteNoteById(noteId)
    }

    /**
     * Atomically deletes all notes, action items, note tags, and embeddings
     * (and triggers FTS cleanup).
     * If [deleteTags] is true, also clears the global tags lookup table.
     */
    @Transaction
    suspend fun deleteAllNotesCascade(deleteTags: Boolean = true) {
        deleteAllActions()
        deleteAllNoteTags()
        if (deleteTags) {
            deleteAllTags()
        }
        deleteAllEmbeddings()
        deleteAllNoteRows()
    }
}
