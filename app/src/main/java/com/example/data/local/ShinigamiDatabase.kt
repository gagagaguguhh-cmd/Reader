package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MangaEntity::class,
        ChapterEntity::class,
        ReadingHistoryEntity::class,
        DownloadTaskEntity::class,
        LocalComicEntity::class
    ],
    version = 7,
    exportSchema = true
)
abstract class ShinigamiDatabase : RoomDatabase() {
    abstract fun mangaDao(): MangaDao
    abstract fun chapterDao(): ChapterDao
    abstract fun historyDao(): HistoryDao
    abstract fun downloadTaskDao(): DownloadTaskDao
    abstract fun localComicDao(): LocalComicDao

    companion object {
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_manga_lastReadAt` ON `manga` (`lastReadAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_manga_updatedAt` ON `manga` (`updatedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_manga_shelf` ON `manga` (`shelf`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapters_mangaId_isDownloaded` ON `chapters` (`mangaId`, `isDownloaded`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapters_isRead_isDownloaded` ON `chapters` (`isRead`, `isDownloaded`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_download_tasks_mangaId_status` ON `download_tasks` (`mangaId`, `status`)")
            }
        }

        // Register explicit Migration(from, to) objects here on every future schema bump.
        fun create(context: Context): ShinigamiDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ShinigamiDatabase::class.java,
                "shinigami_reader.db"
            )
                .addMigrations(MIGRATION_6_7)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
