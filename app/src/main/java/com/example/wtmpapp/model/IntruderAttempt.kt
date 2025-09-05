package com.example.wtmpapp.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Date

@Entity(tableName = "intruder_attempts")
data class IntruderAttempt(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val photoPath: String = "",
    val failedAttempts: Int = 1
) {
    fun getFormattedDate(): String {
        return Date(timestamp).toString()
    }
}