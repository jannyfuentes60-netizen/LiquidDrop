package djfaraon.pocoyitube.music.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val videoId: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String,
    val sourceUrl: String,
    val mode: String,
    val formatExt: String,
    val qualityLabel: String,
    val status: String,
    val progress: Float = 0f,
    val etaSeconds: Long = -1L,
    val statusLine: String = "",
    val fileUri: String? = null,
    val filePath: String? = null,
    val fileSizeBytes: Long = 0L,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    // 5.5: metadata para E y menú (ir a álbum/artista) también en
    // la descarga ya guardada y al reintentar.
    val explicit: Boolean = false,
    val artistBrowseId: String? = null,
    val albumBrowseId: String? = null,
    val albumTitle: String? = null,
    val year: Int? = null
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val lastUsedAt: Long = System.currentTimeMillis()
)

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING') ORDER BY createdAt ASC")
    fun observeActiveDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadEntity?

    @Query("SELECT COUNT(*) FROM downloads")
    suspend fun countAll(): Int

    @Query("SELECT fileUri FROM downloads WHERE fileUri IS NOT NULL")
    suspend fun getAllFileUris(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DownloadEntity)

    @Query("UPDATE downloads SET status = :status, progress = :progress, etaSeconds = :eta, statusLine = :line WHERE id = :id")
    suspend fun updateProgress(id: String, status: String, progress: Float, eta: Long, line: String)

    @Query("UPDATE downloads SET status = :status, progress = 100.0, fileUri = :fileUri, filePath = :filePath, fileSizeBytes = :sizeBytes, statusLine = :line, errorMessage = null WHERE id = :id")
    suspend fun markCompleted(id: String, status: String, fileUri: String?, filePath: String?, sizeBytes: Long, line: String)

    @Query("UPDATE downloads SET status = :status, errorMessage = :error, statusLine = :line WHERE id = :id")
    suspend fun markFailed(id: String, status: String, error: String?, line: String)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM downloads WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun clearFinished()
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY lastUsedAt DESC LIMIT 12")
    fun observeRecentQueries(): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history ORDER BY lastUsedAt DESC LIMIT 5")
    suspend fun getTopQueries(): List<SearchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun delete(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearAll()
}
