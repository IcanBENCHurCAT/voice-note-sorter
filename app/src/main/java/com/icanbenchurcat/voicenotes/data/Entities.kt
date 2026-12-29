// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.PrimaryKey

/** Explicit lifecycle / filing state for a [Note]. */
enum class NoteStatus {
    RECORDED,
    TRANSCRIBED,
    SORTED,
    NEEDS_REVIEW
}

/** Origin media type for a [Note]. */
enum class NoteSourceType {
    AUDIO,
    IMAGE
}

@Entity(tableName = "notes")
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAtEpochMs: Long,
    val audioPath: String = "",
    val transcript: String = "",
    val title: String = "",
    val summary: String = "",
    val bucketKind: String = "INBOX",
    /** FULL / CORE / MINIMAL - the tier that actually processed the note. */
    val tierUsed: String = "MINIMAL",
    /** Comma-separated per-stage status, e.g. "transcribe:OK,bucket:OK". */
    val stageStatus: String = "",
    /** RECORDED / TRANSCRIBED / SORTED / NEEDS_REVIEW */
    @ColumnInfo(defaultValue = "'RECORDED'")
    val status: String = NoteStatus.RECORDED.name,
    /** AUDIO / IMAGE */
    @ColumnInfo(defaultValue = "'AUDIO'")
    val sourceType: String = NoteSourceType.AUDIO.name,
    /** App-private image path in filesDir/images/ for IMAGE notes. */
    @ColumnInfo(defaultValue = "''")
    val imagePath: String = ""
)

@Entity(tableName = "buckets")
data class Bucket(
    @PrimaryKey val kind: String,
    val name: String
)

@Entity(tableName = "action_items")
data class ActionItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val text: String,
    val dueAtEpochMs: Long? = null,
    val done: Boolean = false,
    @ColumnInfo(defaultValue = "NULL")
    val person: String? = null,
    @ColumnInfo(defaultValue = "1")
    val approved: Boolean = true
)

/**
 * Action item joined with its parent note title for cross-note display.
 */
data class ActionItemWithNote(
    val id: Long,
    val noteId: Long,
    val text: String,
    val dueAtEpochMs: Long? = null,
    val done: Boolean = false,
    val noteTitle: String = "",
    val person: String? = null,
    val approved: Boolean = true
)

@Entity(tableName = "tags")
data class Tag(@PrimaryKey val name: String)

@Entity(tableName = "note_tags", primaryKeys = ["noteId", "tagName"])
data class NoteTag(val noteId: Long, val tagName: String)

/** Full-text index over the human-readable fields; search works on
 *  every tier, semantic search (Tier 3) layers on top via NoteEmbedding. */
@Fts4(contentEntity = Note::class)
@Entity(tableName = "notes_fts")
data class NoteFts(
    val title: String,
    val transcript: String,
    val summary: String
)

/** Persisted semantic embedding vector for a [Note], tagged with the producing [modelId]. */
@Entity(tableName = "note_embeddings")
data class NoteEmbedding(
    @PrimaryKey val noteId: Long,
    val modelId: String,
    val dimension: Int,
    val vectorBlob: ByteArray,
    val updatedAtEpochMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as NoteEmbedding

        if (noteId != other.noteId) return false
        if (modelId != other.modelId) return false
        if (dimension != other.dimension) return false
        if (!vectorBlob.contentEquals(other.vectorBlob)) return false
        if (updatedAtEpochMs != other.updatedAtEpochMs) return false

        return true
    }

    override fun hashCode(): Int {
        var result = noteId.hashCode()
        result = 31 * result + modelId.hashCode()
        result = 31 * result + dimension
        result = 31 * result + vectorBlob.contentHashCode()
        result = 31 * result + updatedAtEpochMs.hashCode()
        return result
    }
}
