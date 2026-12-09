package dev.fexed.onthisday

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

object Scheduler {
    val DEFAULT_TIMES = listOf(
        LocalTime.of(9, 0),
        LocalTime.of(14, 0),
        LocalTime.of(19, 0)
    )
    const val MAX_TIMES = 24
    private const val WORK_NAME_PREFIX = "on_this_day_notification_"
    private const val WORK_TAG = "on_this_day_notification"

    /** Enqueues one 24h periodic job per target time; KEEP makes this safe to call on every launch. */
    fun schedule(
        context: Context,
        times: List<LocalTime> = DEFAULT_TIMES,
        replaceExisting: Boolean = false
    ) {
        require(times.size <= MAX_TIMES)
        require(times == times.distinct().sorted())

        val workManager = WorkManager.getInstance(context)
        (0 until MAX_TIMES).forEach { index ->
            val name = "$WORK_NAME_PREFIX$index"
            if (index >= times.size) {
                workManager.cancelUniqueWork(name)
            }
        }

        // Cancel schedules created by the original fixed-hour scheduler.
        listOf(9, 14, 19).forEach { hour ->
            workManager.cancelUniqueWork("on_this_day_$hour")
        }

        val constraints = Constraints.Builder().setRequiredNetworkType(
            NetworkType.CONNECTED
        ).build()
        times.forEachIndexed { index, time ->
            val request = PeriodicWorkRequestBuilder<OnThisDayWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delayUntil(time, LocalDateTime.now()))
                .setConstraints(constraints)
                .addTag(WORK_TAG)
                .build()
            workManager.enqueueUniquePeriodicWork(
                "$WORK_NAME_PREFIX$index",
                if (replaceExisting) ExistingPeriodicWorkPolicy.REPLACE
                else ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    fun scheduleDebugNotification(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<OnThisDayWorker>()
            .setInitialDelay(1, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "on_this_day_debug_notification",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun delayUntil(time: LocalTime, now: LocalDateTime): Duration {
        var target = now.toLocalDate().atTime(time)
        if (!target.isAfter(now)) target = target.plusDays(1)
        return Duration.between(now, target)
    }
}
