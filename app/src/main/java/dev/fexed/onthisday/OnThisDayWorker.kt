package dev.fexed.onthisday

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.time.LocalDate

class OnThisDayWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val today = LocalDate.now()
        val store = HistoryStore(applicationContext)
        return try {
            val events = WikiApi.fetchEvents(today.monthValue, today.dayOfMonth)
            val sentIds = store.current().map { it.id }.toSet()
            val item = EventPicker.pick(today, events, sentIds, System.currentTimeMillis())
                ?: return Result.failure()
            store.add(item)
            Notifier.send(applicationContext, item)
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
