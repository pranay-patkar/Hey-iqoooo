package com.heyiq.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MacroDao {
    @Query("SELECT * FROM saved_macros ORDER BY createdAtEpochMs DESC")
    fun observeAll(): Flow<List<SavedMacroEntity>>

    @Query("SELECT * FROM saved_macros WHERE LOWER(voiceTrigger) = LOWER(:trigger) LIMIT 1")
    suspend fun findByTrigger(trigger: String): SavedMacroEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(macro: SavedMacroEntity): Long

    @Query("UPDATE saved_macros SET runCount = runCount + 1 WHERE id = :macroId")
    suspend fun incrementRunCount(macroId: Long)

    @Query("DELETE FROM saved_macros WHERE id = :macroId")
    suspend fun deleteById(macroId: Long)
}

@Dao
interface PreferenceDao {
    @Query("SELECT * FROM user_preferences WHERE key = :key LIMIT 1")
    suspend fun get(key: String): UserPreferenceEntity?

    @Query("SELECT * FROM user_preferences")
    fun observeAll(): Flow<List<UserPreferenceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pref: UserPreferenceEntity)
}

@Dao
interface ActionLogDao {
    @Query("SELECT * FROM action_logs ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 30): Flow<List<ActionLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ActionLogEntity): Long

    @Query("DELETE FROM action_logs")
    suspend fun clearAll()
}
