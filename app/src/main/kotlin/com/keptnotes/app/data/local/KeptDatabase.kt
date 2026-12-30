package com.keptnotes.app.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val localId: String,
    val remoteId: Long? = null,
    val syncId: String,
    val title: String = "",
    val bodyText: String = "",
    val bodyHtml: String = "",
    val bgColor: String = "",
    val bgImage: String = "",
    val pattern: String = "",
    val isChecklist: Boolean = false,
    val checkBoxesJson: String = "[]",
    val imagesJson: String = "[]",
    val labelsJson: String = "[]",
    val binder: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val trashed: Boolean = false,
    val locked: Boolean = false,
    val sortOrder: Long = 0L,
    val createdAt: String = "",
    val updatedAt: String = "",
    val dirty: Boolean = false,
    val pendingDelete: Boolean = false,
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE pendingDelete = 0 ORDER BY pinned DESC, sortOrder DESC")
    fun observeAllVisible(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes")
    suspend fun getAll(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE localId = :localId LIMIT 1")
    suspend fun getByLocalId(localId: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE remoteId = :remoteId LIMIT 1")
    suspend fun getByRemoteId(remoteId: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE syncId = :syncId LIMIT 1")
    suspend fun getBySyncId(syncId: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE dirty = 1 OR pendingDelete = 1")
    suspend fun getDirtyOrPendingDelete(): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<NoteEntity>)

    @Query("DELETE FROM notes WHERE localId = :localId")
    suspend fun deleteByLocalId(localId: String)

    @Query("DELETE FROM notes WHERE trashed = 1 AND pendingDelete = 0 AND remoteId IS NULL")
    suspend fun purgeLocalOnlyTrash()
}

@Database(
    entities = [NoteEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class KeptDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN bgImage TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN pattern TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE notes ADD COLUMN imagesJson TEXT NOT NULL DEFAULT '[]'")
            }
        }
    }
}
