package com.example.wtmpapp.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.wtmpapp.model.IntruderAttempt
import kotlinx.coroutines.flow.Flow

@Dao
interface IntruderDao {

    @Insert
    suspend fun insert(intruderAttempt: IntruderAttempt)

    @Query("SELECT * FROM intruder_attempts ORDER BY timestamp DESC")
    fun getAllAttempts(): Flow<List<IntruderAttempt>>

    @Query("SELECT * FROM intruder_attempts WHERE id = :id")
    suspend fun getAttemptById(id: Long): IntruderAttempt?

    @Query("DELETE FROM intruder_attempts")
    suspend fun deleteAllAttempts()
}