package com.dormsign.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.dormsign.app.MainActivity
import com.dormsign.app.R
import com.dormsign.app.core.protocol.SignActivityInfo
import com.dormsign.app.data.DeadlineItem
import com.dormsign.app.data.DeadlineType

object NotificationHelper {
    const val CHANNEL_MONITOR = "channel_monitor_service"
    const val CHANNEL_SIGN = "channel_sign_alert"
    const val CHANNEL_DEADLINE = "channel_deadline_alert"

    const val NOTIF_ID_MONITOR = 1001

    const val EXTRA_NAV_TAB = "extra_nav_tab"
    const val EXTRA_ACTIVE_ID = "extra_active_id"
    const val EXTRA_CLASS_ID = "extra_class_id"
    const val EXTRA_COURSE_ID = "extra_course_id"
    const val EXTRA_COURSE_NAME = "extra_course_name"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_MONITOR, "后台签到值守", NotificationManager.IMPORTANCE_LOW).apply {
                description = "保持后台监听学习通签到活动"
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_SIGN, "签到提醒与结果", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "收到新签到、一键签到或自动签到结果通知"
                enableVibration(true)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DEADLINE, "作业与考试截止提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "作业/考试临近截止前的高优先级提醒"
                enableVibration(true)
            }
        )
    }

    fun buildMonitorNotification(context: Context, statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_pleiades)
            .setContentTitle("Pleiades 后台值守中")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    fun notifyNewSign(
        context: Context,
        activity: SignActivityInfo,
        canQuickSign: Boolean,
        hint: String
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notifId = (2000 + (activity.activeId % 50000)).toInt()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ACTIVE_ID, activity.activeId)
            putExtra(EXTRA_CLASS_ID, activity.classId)
            putExtra(EXTRA_COURSE_ID, activity.courseId)
            putExtra(EXTRA_COURSE_NAME, activity.courseName)
        }
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_SIGN)
            .setSmallIcon(R.drawable.ic_stat_pleiades)
            .setContentTitle("发现新签到：${activity.courseName}")
            .setContentText("${activity.signType.displayName} · $hint")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)

        if (canQuickSign) {
            val quickIntent = Intent(context, QuickSignReceiver::class.java).apply {
                action = QuickSignReceiver.ACTION_QUICK_SIGN
                putExtra(EXTRA_ACTIVE_ID, activity.activeId)
                putExtra(EXTRA_CLASS_ID, activity.classId)
                putExtra(EXTRA_COURSE_ID, activity.courseId)
                putExtra(EXTRA_COURSE_NAME, activity.courseName)
            }
            val quickPending = PendingIntent.getBroadcast(
                context,
                notifId + 100000,
                quickIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "一键全寝室签到", quickPending)
        }

        manager.notify(notifId, builder.build())
    }

    fun notifySignResult(context: Context, title: String, summary: String, notifId: Int) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val openPending = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_SIGN)
            .setSmallIcon(R.drawable.ic_stat_pleiades)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
        manager.notify(notifId, notification)
    }

    fun notifyDeadline(context: Context, item: DeadlineItem, remainLabel: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notifId = 80000 + (item.id.hashCode() and 0x7FFF)
        val typeTag = when (item.type) {
            DeadlineType.WORK -> "作业"
            DeadlineType.EXAM -> "考试"
            DeadlineType.QUIZ -> "测验"
            DeadlineType.BOOK_DUE -> "还书"
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAV_TAB, "deadlines")
        }
        val pending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val body = "${item.courseName} · 截止 ${item.deadlineText.ifBlank { "即将到期" }}（$remainLabel）"
        val notification = NotificationCompat.Builder(context, CHANNEL_DEADLINE)
            .setSmallIcon(R.drawable.ic_stat_pleiades)
            .setContentTitle("[$typeTag 即将截止] ${item.title}")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        manager.notify(notifId, notification)
    }
}
