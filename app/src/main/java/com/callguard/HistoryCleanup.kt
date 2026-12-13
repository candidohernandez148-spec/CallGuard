package com.callguard

import android.app.job.*
import android.content.ComponentName
import android.content.Context

class HistoryCleanup : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try { runCatching { CallPolicy(this).pruneHistory() } }
            finally { jobFinished(params, false) }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val JOB = 304
        fun schedule(context: Context, enabled: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (!enabled) jobs.cancel(JOB)
            else if (jobs.getPendingJob(JOB) == null) {
                jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, HistoryCleanup::class.java))
                    .setPeriodic(86_400_000L).setPersisted(true).build())
            }
        }
    }
}
