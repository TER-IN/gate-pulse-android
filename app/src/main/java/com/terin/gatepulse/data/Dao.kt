package com.terin.gatepulse.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AnalysisDao {
    @Query("SELECT * FROM analyses ORDER BY createdAtMillis DESC")
    fun observeAnalyses(): Flow<List<AnalysisEntity>>

    @Query("SELECT * FROM analyses WHERE id = :id")
    fun observeAnalysis(id: String): Flow<AnalysisEntity?>

    @Query("SELECT * FROM analyses WHERE id = :id")
    suspend fun getAnalysis(id: String): AnalysisEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnalysis(analysis: AnalysisEntity)

    @Query("UPDATE analyses SET status = :status, progressPercent = :progress, errorMessage = :error, statusMessage = :message WHERE id = :id")
    suspend fun updateStatus(id: String, status: AnalysisStatus, progress: Int, error: String? = null, message: String? = null)

    @Query("UPDATE analyses SET status = :status, progressPercent = 100, sourceDurationSec = :duration, totalEvents = :totalEvents, errorMessage = NULL, statusMessage = NULL WHERE id = :id")
    suspend fun completeAnalysis(id: String, status: AnalysisStatus, duration: Double, totalEvents: Int)

    @Query("DELETE FROM analyses WHERE id = :id")
    suspend fun deleteAnalysis(id: String)
}

@Dao
interface EventDao {
    @Query("SELECT * FROM events WHERE analysisId = :analysisId ORDER BY startSec ASC")
    fun observeEventsByTime(analysisId: String): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE analysisId = :analysisId ORDER BY rank ASC")
    fun observeEventsByRank(analysisId: String): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE analysisId = :analysisId ORDER BY rank ASC")
    suspend fun getEvents(analysisId: String): List<EventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvents(events: List<EventEntity>)

    @Query("DELETE FROM events WHERE analysisId = :analysisId")
    suspend fun deleteEvents(analysisId: String)
}
