package com.terin.gatepulse.worker

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.terin.gatepulse.GatePulseApplication
import com.terin.gatepulse.R
import com.terin.gatepulse.analysis.AnalysisEngine
import com.terin.gatepulse.analysis.AnalysisSettings
import com.terin.gatepulse.data.AnalysisStatus
import kotlinx.coroutines.CancellationException
import java.io.File

class AnalysisWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ANALYSIS_ID) ?: return Result.failure()
        val app = applicationContext as GatePulseApplication
        val analysis = app.database.analysisDao().getAnalysis(id) ?: return Result.failure()
        return try {
            app.database.analysisDao().updateStatus(id, AnalysisStatus.RUNNING, 1, message = "Queued")
            setForeground(createForegroundInfo(analysis.progressPercent.coerceAtLeast(1), "Queued"))
            var lastProgress = analysis.progressPercent.coerceAtLeast(1)
            var lastStage = "Queued"
            var lastPublishAt = SystemClock.elapsedRealtime()
            fun publish(progress: Int, stage: String, force: Boolean = false) {
                if (isStopped) throw CancellationException("Analysis cancelled")
                val boundedProgress = progress.coerceIn(0, 100)
                val now = SystemClock.elapsedRealtime()
                val changed = boundedProgress != lastProgress || stage != lastStage
                val enoughTimePassed = now - lastPublishAt >= MIN_PROGRESS_UPDATE_MS
                if (!force && (!changed || !enoughTimePassed)) return

                lastProgress = boundedProgress
                lastStage = stage
                lastPublishAt = now
                setForegroundAsync(createForegroundInfo(boundedProgress, stage))
                kotlinx.coroutines.runBlocking {
                    app.database.analysisDao().updateStatus(id, AnalysisStatus.RUNNING, boundedProgress, message = stage)
                }
            }
            val engine = AnalysisEngine(applicationContext)
            val output = engine.analyze(
                analysisId = id,
                sourceUri = Uri.parse(analysis.sourceUri),
                sourceDisplayName = analysis.sourceDisplayName,
                outputDir = File(analysis.outputDirectory),
                settings = AnalysisSettings.fromJson(analysis.settingsJson),
                shouldContinue = { !isStopped },
            ) { progress, stage ->
                publish(progress, stage)
            }
            publish(100, "Completed", force = true)
            app.database.eventDao().deleteEvents(id)
            app.database.eventDao().insertEvents(output.events)
            app.database.analysisDao().completeAnalysis(id, AnalysisStatus.COMPLETED, output.durationSec, output.events.size)
            Result.success()
        } catch (cancelled: CancellationException) {
            app.database.analysisDao().updateStatus(id, AnalysisStatus.CANCELLED, 0, message = applicationContext.getString(R.string.cancelled))
            Result.failure()
        } catch (throwable: Throwable) {
            app.database.analysisDao().updateStatus(id, AnalysisStatus.FAILED, 0, throwable.message ?: applicationContext.getString(R.string.analysis_failed))
            Result.failure()
        }
    }

    private fun createForegroundInfo(progress: Int, stage: String): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, createNotification(progress, stage), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, createNotification(progress, stage))
        }

    private fun createNotification(progress: Int, stage: String): Notification =
        NotificationCompat.Builder(applicationContext, GatePulseApplication.ANALYSIS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(applicationContext.getString(R.string.analysis_running))
            .setContentText("$stage - $progress%")
            .setOngoing(true)
            .setProgress(100, progress.coerceIn(0, 100), false)
            .build()

    companion object {
        const val KEY_ANALYSIS_ID = "analysis_id"
        private const val NOTIFICATION_ID = 1001
        private const val MIN_PROGRESS_UPDATE_MS = 1_000L
    }
}
