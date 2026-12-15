package com.heyiq.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SavedMacroEntity::class,
        UserPreferenceEntity::class,
        ActionLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class HeyIqDatabase : RoomDatabase() {
    abstract fun macroDao(): MacroDao
    abstract fun preferenceDao(): PreferenceDao
    abstract fun actionLogDao(): ActionLogDao

    companion object {
        private const val DB_NAME = "hey_iq_local.db"

        fun create(context: Context): HeyIqDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                HeyIqDatabase::class.java,
                DB_NAME
            )
                .fallbackToDestructiveMigration()
                .build()
    }
}
