package code.name.monkey.retromusic.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_23_24 = object : Migration(23, 24) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("DROP TABLE LyricsEntity")
        database.execSQL("DROP TABLE BlackListStoreEntity")
    }
}

val MIGRATION_24_25 = object : Migration(24, 25) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `TagEntity` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `key` TEXT NOT NULL)")
        database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_TagEntity_key` ON `TagEntity` (`key`)")
        database.execSQL("CREATE TABLE IF NOT EXISTS `SongTagEntity` (`tagId` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `path` TEXT NOT NULL, `duration` INTEGER NOT NULL, PRIMARY KEY(`tagId`, `songId`))")
        database.execSQL("CREATE TABLE IF NOT EXISTS `CommentEntity` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `path` TEXT NOT NULL, `duration` INTEGER NOT NULL, `text` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
    }
}

val MIGRATION_25_26 = object : Migration(25, 26) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("CREATE TABLE IF NOT EXISTS `MarkerEntity` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `path` TEXT NOT NULL, `duration` INTEGER NOT NULL, `position` INTEGER NOT NULL, `label` TEXT NOT NULL)")
        database.execSQL("CREATE TABLE IF NOT EXISTS `ListenEntity` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `path` TEXT NOT NULL, `duration` INTEGER NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `playedAt` INTEGER NOT NULL)")
    }
}
