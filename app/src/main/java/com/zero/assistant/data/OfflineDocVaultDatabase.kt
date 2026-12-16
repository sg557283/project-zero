package com.zero.assistant.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(
    tableName = "offline_documents",
    indices = [Index(value = ["name"], unique = true)],
)
data class OfflineDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "imported_at") val importedAt: Long,
)

@Entity(
    tableName = "offline_document_chunks",
    foreignKeys = [
        ForeignKey(
            entity = OfflineDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["document_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["document_id", "chunk_index"])],
)
data class OfflineDocumentChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "document_id") val documentId: Long,
    @ColumnInfo(name = "chunk_index") val chunkIndex: Int,
    val text: String,
)

data class OfflineDocumentSummary(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "chunk_count") val chunkCount: Int,
    @ColumnInfo(name = "imported_at") val importedAt: Long,
)

@Dao
interface OfflineDocVaultDao {
    @Query(
        "SELECT d.id, d.name, COUNT(c.id) AS chunk_count, d.imported_at FROM offline_documents d " +
            "LEFT JOIN offline_document_chunks c ON c.document_id = d.id " +
            "GROUP BY d.id ORDER BY d.imported_at DESC",
    )
    suspend fun documentSummaries(): List<OfflineDocumentSummary>

    @Query("SELECT text FROM offline_document_chunks ORDER BY document_id, chunk_index")
    suspend fun allChunkText(): List<String>

    @Query("DELETE FROM offline_documents WHERE name = :name")
    suspend fun deleteDocumentByName(name: String)

    @Insert
    suspend fun insertDocument(document: OfflineDocumentEntity): Long

    @Insert
    suspend fun insertChunks(chunks: List<OfflineDocumentChunkEntity>)
}

@Database(
    entities = [OfflineDocumentEntity::class, OfflineDocumentChunkEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class OfflineDocVaultDatabase : RoomDatabase() {
    abstract fun offlineDocVaultDao(): OfflineDocVaultDao

    companion object {
        @Volatile private var instance: OfflineDocVaultDatabase? = null

        fun get(context: Context): OfflineDocVaultDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    OfflineDocVaultDatabase::class.java,
                    "zero_offline_doc_vault.db",
                ).build().also { instance = it }
            }
    }
}
