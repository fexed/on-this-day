package dev.fexed.onthisday

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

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
            val picture = try {
                withTimeoutOrNull(4_500) {
                    val image = EventImages.resolve(item.articleUrls) ?: return@withTimeoutOrNull null
                    val data = EventImages.load(image) ?: return@withTimeoutOrNull null
                    val bitmap = EventImages.bitmap(data) ?: return@withTimeoutOrNull null
                    image to bitmap
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                Log.w("OnThisDayWorker", "Image processing failed", e)
                null
            }
            if (picture == null && item.articleUrls.isNotEmpty()) {
                Log.w("OnThisDayWorker", "Image unavailable; sending text-only notification")
            }
            val saved = item.copy(image = picture?.first)
            store.add(saved)
            Notifier.send(applicationContext, saved, picture?.second)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("OnThisDayWorker", "Unable to deliver event", e)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
