package com.trafade.browser.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ProfileEntity::class, SpaceEntity::class, SpaceProfileEntity::class, HistoryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class TrafadeDatabase : RoomDatabase() {

    abstract fun dao(): TrafadeDao

    companion object {
        @Volatile
        private var instance: TrafadeDatabase? = null

        fun get(context: Context): TrafadeDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TrafadeDatabase::class.java,
                    "trafade.db"
                ).build().also { instance = it }
            }
    }
}
