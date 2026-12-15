package com.heyiq.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_macros")
data class SavedMacroEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val voiceTrigger: String,
    val stepsJson: String,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val runCount: Int = 0
)

@Entity(tableName = "user_preferences")
data class UserPreferenceEntity(
    @PrimaryKey
    val key: String,
    val value: String,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "action_logs")
data class ActionLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val command: String,
    val route: String,
    val summary: String,
    val latencyMs: Long,
    val success: Boolean,
    val timestampEpochMs: Long = System.currentTimeMillis()
)
