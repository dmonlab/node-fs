package com.dmonlab.lattice.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RemoteConnectionEntity::class,
        BookmarkEntity::class,
        PendingOperationEntity::class,
        TrashItemEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class LatticeDatabase : RoomDatabase() {
    abstract fun remoteConnectionDao(): RemoteConnectionDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun pendingOperationDao(): PendingOperationDao
    abstract fun trashItemDao(): TrashItemDao

    companion object {
        fun create(context: Context): LatticeDatabase =
            Room.databaseBuilder(context.applicationContext, LatticeDatabase::class.java, "lattice.db")
                .build()
    }
}
