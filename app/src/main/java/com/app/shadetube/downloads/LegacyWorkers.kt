package com.app.shadetube.downloads

import android.content.Context
import androidx.work.WorkerParameters

// WorkManager persists these names across upgrades.
class DownloadWorker(context: Context, params: WorkerParameters) : com.app.blank.downloads.DownloadWorker(context, params)
class SyncWorker(context: Context, params: WorkerParameters) : com.app.blank.downloads.SyncWorker(context, params)
