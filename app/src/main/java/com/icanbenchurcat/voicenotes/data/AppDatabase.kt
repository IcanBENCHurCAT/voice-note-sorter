// SPDX-License-Identifier: Apache-2.0

package com.icanbenchurcat.voicenotes.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Note::class,
        Bucket::class,
        ActionItem::class,
        Tag::class,
        NoteTag::class,
        NoteFts::class,
        NoteEmbedding::class
    ],
    version = 6,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN status TEXT NOT NULL DEFAULT 'RECORDED'")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `note_embeddings` (
                        `noteId` INTEGER NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `dimension` INTEGER NOT NULL,
                        `vectorBlob` BLOB NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`noteId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN sourceType TEXT NOT NULL DEFAULT 'AUDIO'")
                db.execSQL("ALTER TABLE notes ADD COLUMN imagePath TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE action_items ADD COLUMN person TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE action_items ADD COLUMN approved INTEGER NOT NULL DEFAULT 1")
            }
        }

        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, AppDatabase::class.java, "voice-notes.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        // Seed default buckets on database creation
                        val defaultBuckets = listOf(
                            "IDEA" to "Ideas",
                            "TASK" to "Tasks",
                            "LIST" to "Lists",
                            "NOTE" to "Notes",
                            "INBOX" to "Inbox"
                        )
                        for ((kind, name) in defaultBuckets) {
                            db.execSQL("INSERT OR IGNORE INTO buckets (kind, name) VALUES ('$kind', '$name')")
                        }
                    }
                })
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
                .also { instance = it }
        }
    }
}
