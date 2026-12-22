package com.dmonlab.nodefs.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RemoteConnectionEntity::class,
        BookmarkEntity::class,
        PendingOperationEntity::class,
        TrashItemEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class NodeFsDatabase : RoomDatabase() {
    abstract fun remoteConnectionDao(): RemoteConnectionDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun pendingOperationDao(): PendingOperationDao
    abstract fun trashItemDao(): TrashItemDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE remote_connections ADD COLUMN privateKeyPath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE remote_connections ADD COLUMN encryptedPassphrase TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pending_operations ADD COLUMN encryptedArchivePassword TEXT NOT NULL DEFAULT ''")
            }
        }

        fun create(context: Context): NodeFsDatabase =
            Room.databaseBuilder(context.applicationContext, NodeFsDatabase::class.java, "nodefs.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
