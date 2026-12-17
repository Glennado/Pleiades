package com.dormsign.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.dormsign.app.DormSignApp
import com.dormsign.app.MainActivity
import com.dormsign.app.R
import com.dormsign.app.core.campus.EdusysHtmlParser
import java.time.LocalDate
import java.util.Locale

class TodayScheduleWidgetProvider : AppWidgetProvider() {

    companion object {
        fun requestUpdate(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, TodayScheduleWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            ids.forEach { id -> updateSingleWidget(context, manager, id) }
        }

        private fun updateSingleWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val app = context.applicationContext as? DormSignApp ?: return
            val state = app.store.current
            val today = LocalDate.now()
            val dow = today.dayOfWeek.value
            val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
            val dayLabel = dayLabels.getOrElse(dow - 1) { "" }

            val calendar = state.campusCache.calendar
            val currentWeek = EdusysHtmlParser.currentWeekNumber(calendar, today)
            val badgeText = buildString {
                if (currentWeek != null) append("第${currentWeek}周 · ")
                append(dayLabel)
            }

            val campusCells = state.campusCache.courseTable.cells
            val lines = if (campusCells.isNotEmpty()) {
                campusCells
                    .filter { cell ->
                        cell.dayOfWeek == dow &&
                            (currentWeek == null || cell.weeks.isEmpty() || currentWeek in cell.weeks)
                    }
                    .sortedBy { it.slotIndex }
                    .take(5)
                    .map { cell ->
                        val loc = if (cell.place.isNotBlank()) " @${cell.place}" else ""
                        "${cell.startAt.ifBlank { "第${cell.slotIndex + 1}节" }}  ${cell.courseName}$loc"
                    }
            } else {
                state.lessonSchedule.lessons
                    .filter { it.dayOfWeek == dow }
                    .sortedBy { it.startMinuteOfDay }
                    .take(5)
                    .map { lesson ->
                        val start = String.format(
                            Locale.US,
                            "%02d:%02d",
                            lesson.startMinuteOfDay / 60,
                            lesson.startMinuteOfDay % 60
                        )
                        val loc = if (lesson.location.isNotBlank()) " @${lesson.location}" else ""
                        "$start  ${lesson.courseName}$loc"
                    }
            }

            val bodyText = when {
                lines.isNotEmpty() -> lines.joinToString("\n")
                campusCells.isNotEmpty() || state.lessonSchedule.lessons.isNotEmpty() -> "今天没有排课，祝你度过愉快的一天"
                else -> "尚未缓存课表，点击进入 Pleiades 同步"
            }

            val pendingDeadlines = state.deadlines.count { !it.isCompleted && !it.isIgnored }
            val footerText = if (pendingDeadlines > 0) {
                "待办 DDL（含作业/考试/还书）：$pendingDeadlines 项"
            } else {
                "暂无临近 DDL · 点击打开 Pleiades"
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val views = RemoteViews(context.packageName, R.layout.widget_today_schedule).apply {
                setTextViewText(R.id.widget_week_badge, badgeText)
                setTextViewText(R.id.widget_courses_body, bodyText)
                setTextViewText(R.id.widget_footer, footerText)
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            }
            manager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { id -> updateSingleWidget(context, appWidgetManager, id) }
    }
}
