package com.dormsign.app.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dormsign.app.DormSignApp
import com.dormsign.app.core.campus.LibspApi
import com.dormsign.app.core.protocol.CourseAndLessonApi
import com.dormsign.app.core.protocol.DeadlineApi
import com.dormsign.app.data.DeadlineItem
import com.dormsign.app.data.DeadlineType
import java.util.concurrent.TimeUnit

class DeadlineSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val WORK_NAME = "dormsign_deadline_sync"

        fun schedule(context: Context, intervalHours: Int, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val hours = intervalHours.coerceIn(1, 24).toLong()
            val req = PeriodicWorkRequestBuilder<DeadlineSyncWorker>(hours, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as DormSignApp
        val session = app.clientManager.getPrimarySession() ?: return Result.success()

        return runCatching {
            val courses = CourseAndLessonApi.getCourses(session)
            val syncResult = DeadlineApi.fetchAllDeadlines(session, courses)
            val ignoredIds = app.store.current.deadlines.filter { it.isIgnored }.map { it.id }.toSet()

            val bookDueItems = if (app.store.current.campusAccount != null) {
                runCatching {
                    val loanPage = app.campusManager.libsp.currentLoans()
                    app.store.update { it.copy(campusCache = it.campusCache.copy(loans = loanPage.items)) }
                    loanPage.items.mapNotNull { LibspApi.loanToDeadlineItem(it, session.phone) }
                }.getOrElse {
                    app.store.current.deadlines.filter { it.type == DeadlineType.BOOK_DUE }
                }
            } else {
                app.store.current.deadlines.filter { it.type == DeadlineType.BOOK_DUE }
            }

            val merged = (syncResult.items + bookDueItems).map { item ->
                if (item.id in ignoredIds) item.copy(isIgnored = true) else item
            }

            val updatedReminded = checkAndNotifyDeadlines(app, merged)
            val others = app.store.current.deadlines.filter {
                it.accountPhone != session.phone && it.type != DeadlineType.BOOK_DUE
            }
            app.store.update { data ->
                data.copy(
                    deadlines = DeadlineApi.sortDeadlines(others + merged),
                    lastDeadlineSyncTime = System.currentTimeMillis(),
                    remindedDeadlineKeys = updatedReminded
                )
            }
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    private fun checkAndNotifyDeadlines(app: DormSignApp, items: List<DeadlineItem>): Set<String> {
        val now = System.currentTimeMillis()
        val thresholds = app.store.current.monitorSettings.remindBeforeHours.sorted()
        val reminded = app.store.current.remindedDeadlineKeys.toMutableSet()

        items.forEach { item ->
            if (item.isCompleted || item.isIgnored) return@forEach
            val ddl = item.deadlineMillis ?: return@forEach
            val remainMs = ddl - now
            if (remainMs <= 0L) return@forEach
            val remainHours = remainMs / 3_600_000.0

            val matchedThreshold = thresholds.firstOrNull { remainHours <= it.toDouble() } ?: return@forEach
            val key = "${item.id}_h$matchedThreshold"
            if (key in reminded) return@forEach

            val remainLabel = when {
                remainMs < 3_600_000L -> "还剩 ${(remainMs / 60_000L).coerceAtLeast(1)} 分钟"
                remainMs < 86_400_000L -> "还剩 ${"%.1f".format(remainHours)} 小时"
                else -> "还剩 ${remainMs / 86_400_000L} 天"
            }
            NotificationHelper.notifyDeadline(applicationContext, item, remainLabel)
            reminded += key
        }
        return reminded.toList().takeLast(300).toSet()
    }
}
