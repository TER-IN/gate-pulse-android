package com.terin.gatepulse.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class AnalysisStatus { QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED }

@Entity(tableName = "analyses")
data class AnalysisEntity(
    @PrimaryKey val id: String,
    val createdAtMillis: Long,
    val sourceDisplayName: String,
    val sourceUri: String,
    val sourceDurationSec: Double = 0.0,
    val status: AnalysisStatus = AnalysisStatus.QUEUED,
    val outputDirectory: String,
    val totalEvents: Int = 0,
    val progressPercent: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val settingsJson: String,
)

@Entity(
    tableName = "events",
    foreignKeys = [
        ForeignKey(
            entity = AnalysisEntity::class,
            parentColumns = ["id"],
            childColumns = ["analysisId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("analysisId")],
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val analysisId: String,
    val rank: Int,
    val startSec: Double,
    val endSec: Double,
    val durationSec: Double,
    val scoreMax: Double,
    val scoreMean: Double,
    val labelHint: String,
    val clipPath: String,
)
