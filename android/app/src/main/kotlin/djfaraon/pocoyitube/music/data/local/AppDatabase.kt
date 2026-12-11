package djfaraon.pocoyitube.music.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DownloadEntity::class, SearchHistoryEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun searchHistoryDao(): SearchHistoryDao

    companion object {
        // 5.5: columnas de metadata de descarga. Migración real,
        // sin destruir la biblioteca del usuario.
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE downloads ADD COLUMN explicit INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL("ALTER TABLE downloads ADD COLUMN artistBrowseId TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN albumBrowseId TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN albumTitle TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN year INTEGER")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "liquiddrop.db"
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
        }
    }
}
