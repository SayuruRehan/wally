package io.github.sayururehan.wally.sms

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import io.github.sayururehan.wally.WallyApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Looks at the inbox now and then while Wally is closed. Android hides messages with an approval code
 * from most apps for 3 hours and then says nothing, so [SmsReceiver] never hears about them.
 */
class InboxCheck : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch {
            try { (application as WallyApp).catchUp(scan = true) } finally { jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false // The next regular check does the same work.
    }

    companion object {
        private const val ID = 1
        private const val EVERY_MS = 15 * 60_000L // The shortest that Android allows.

        /** Does nothing if the checks are already planned, as starting over would postpone them. */
        fun plan(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(JobInfo.Builder(ID, ComponentName(context, InboxCheck::class.java)).setPeriodic(EVERY_MS).setPersisted(true).build())
        }
    }
}
