package com.zero.assistant.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "ledger_entries", indices = [Index(value = ["timestamp"])])
data class LedgerEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Double,
    val personOrTitle: String,
    val type: String,
    val category: String,
    val timestamp: Long,
)

@Entity(
    tableName = "indexed_captures",
    indices = [Index(value = ["timestamp"]), Index(value = ["isScreenshot"])],
)
data class IndexedCaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uriOrText: String,
    val extractedOcrText: String,
    val isScreenshot: Boolean,
    val timestamp: Long,
)

@Entity(tableName = "place_zones", indices = [Index(value = ["name"], unique = true)])
data class PlaceZoneEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val hasLocation: Boolean,
    val wifiSsid: String?,
    val wifiBssid: String?,
    val autoSilence: Boolean,
    val autoWifi: Boolean,
    val lastTriggeredAt: Long = 0L,
)

@Entity(tableName = "recorded_sessions", indices = [Index(value = ["startedAt"])])
data class RecordedSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val audioPath: String,
    val startedAt: Long,
    val endedAt: Long = 0L,
    val durationMillis: Long = 0L,
)

@Entity(
    tableName = "recording_bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = RecordedSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["sessionId", "timestampMillis"])],
)
data class RecordingBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val timestampMillis: Long,
    val noteTag: String,
    val transcriptSnippet: String = "",
)

@Dao
interface OfflineFeatureDao {
    @Insert
    suspend fun insertLedgerEntry(entry: LedgerEntryEntity): Long

    @Query("SELECT * FROM ledger_entries ORDER BY timestamp DESC LIMIT 200")
    suspend fun recentLedgerEntries(): List<LedgerEntryEntity>

    @Query("SELECT * FROM ledger_entries WHERE timestamp >= :start AND timestamp <= :end ORDER BY timestamp DESC")
    suspend fun ledgerEntriesInRange(start: Long, end: Long): List<LedgerEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCapture(capture: IndexedCaptureEntity): Long

    @Query("SELECT * FROM indexed_captures WHERE uriOrText = :uriOrText LIMIT 1")
    suspend fun captureByUriOrText(uriOrText: String): IndexedCaptureEntity?

    @Upsert
    suspend fun upsertCapture(capture: IndexedCaptureEntity)

    @Query(
        "SELECT * FROM indexed_captures WHERE lower(extractedOcrText) LIKE '%' || lower(:query) || '%' " +
            "OR lower(uriOrText) LIKE '%' || lower(:query) || '%' ORDER BY timestamp DESC LIMIT 30",
    )
    suspend fun searchCaptures(query: String): List<IndexedCaptureEntity>

    @Query("SELECT * FROM indexed_captures WHERE isScreenshot = 0 ORDER BY timestamp DESC LIMIT 1")
    suspend fun mostRecentClipboard(): IndexedCaptureEntity?

    @Query("SELECT * FROM indexed_captures ORDER BY timestamp DESC LIMIT 100")
    suspend fun recentCaptures(): List<IndexedCaptureEntity>

    @Upsert
    suspend fun upsertZone(zone: PlaceZoneEntity)

    @Query("SELECT * FROM place_zones ORDER BY name COLLATE NOCASE")
    suspend fun zones(): List<PlaceZoneEntity>

    @Query("SELECT * FROM place_zones WHERE lower(name) = lower(:name) LIMIT 1")
    suspend fun zoneByName(name: String): PlaceZoneEntity?

    @Query("UPDATE place_zones SET lastTriggeredAt = :timestamp WHERE id = :id")
    suspend fun markZoneTriggered(id: Long, timestamp: Long)

    @Query("DELETE FROM place_zones WHERE id = :id")
    suspend fun deleteZone(id: Long)

    @Insert
    suspend fun insertRecordedSession(session: RecordedSessionEntity)

    @Query("SELECT * FROM recorded_sessions WHERE endedAt = 0 ORDER BY startedAt DESC LIMIT 1")
    suspend fun activeRecordedSession(): RecordedSessionEntity?

    @Query("SELECT * FROM recorded_sessions ORDER BY startedAt DESC LIMIT 30")
    suspend fun recentRecordedSessions(): List<RecordedSessionEntity>

    @Query("UPDATE recorded_sessions SET endedAt = :endedAt, durationMillis = :durationMillis WHERE id = :id")
    suspend fun finishRecordedSession(id: String, endedAt: Long, durationMillis: Long)

    @Insert
    suspend fun insertRecordingBookmark(bookmark: RecordingBookmarkEntity): Long

    @Query("UPDATE recording_bookmarks SET transcriptSnippet = :snippet WHERE id = :id")
    suspend fun updateRecordingTranscript(id: Long, snippet: String)

    @Query("SELECT * FROM recording_bookmarks WHERE sessionId = :sessionId ORDER BY timestampMillis")
    suspend fun recordingBookmarks(sessionId: String): List<RecordingBookmarkEntity>
}

@Database(
    entities = [
        LedgerEntryEntity::class,
        IndexedCaptureEntity::class,
        PlaceZoneEntity::class,
        RecordedSessionEntity::class,
        RecordingBookmarkEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class OfflineFeatureDatabase : RoomDatabase() {
    abstract fun offlineFeatureDao(): OfflineFeatureDao

    companion object {
        @Volatile private var instance: OfflineFeatureDatabase? = null

        fun get(context: Context): OfflineFeatureDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    OfflineFeatureDatabase::class.java,
                    "zero_offline_features.db",
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recorded_sessions` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`audioPath` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER NOT NULL, " +
                        "`durationMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recorded_sessions_startedAt` ON `recorded_sessions` (`startedAt`)",
                )
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recording_bookmarks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionId` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL, `noteTag` TEXT NOT NULL, " +
                        "`transcriptSnippet` TEXT NOT NULL, FOREIGN KEY(`sessionId`) REFERENCES `recorded_sessions`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recording_bookmarks_sessionId_timestampMillis` " +
                        "ON `recording_bookmarks` (`sessionId`, `timestampMillis`)",
                )
            }
        }
    }
}
