package com.app.shadetube.podcasts

import android.content.Context
import androidx.work.WorkerParameters

// WorkManager persists these names across upgrades.
class PodcastRefreshWorker(context: Context, params: WorkerParameters) : com.app.blank.podcasts.PodcastRefreshWorker(context, params)
