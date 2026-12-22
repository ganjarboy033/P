package com.nexoracloud.app.data.index

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nexoracloud.app.data.FeatureSwitches

class SmartGalleryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!FeatureSwitches.smartGalleryAiIndexing) return Result.success()
        return runCatching {
            SmartGalleryIndexer.runPass(applicationContext)
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }
}
