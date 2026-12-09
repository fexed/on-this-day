package dev.fexed.onthisday

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

object Scheduler {
    val HOURS = listOf(9, 14, 19)

    /** Enqueues one 24h periodic job per target hour; KEEP makes this safe to call on every launch. */
    fun schedule(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(
            NetworkType.CONNECTED
        ).build()
        HOURS.forEach { hour ->
            val request = PeriodicWorkRequestBuilder<OnThisDayWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delayUntil(hour, LocalDateTime.now()))
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(
                    "on_this_day_$hour",
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
        }
    }

    fun delayUntil(hour: Int, now: LocalDateTime): Duration {
        var target = now.toLocalDate().atTime(hour, 0)
        if (!target.isAfter(now)) target = target.plusDays(1)
        return Duration.between(now, target)
    }
}
