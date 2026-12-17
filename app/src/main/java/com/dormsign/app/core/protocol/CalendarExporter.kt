package com.dormsign.app.core.protocol

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import com.dormsign.app.data.DeadlineItem
import com.dormsign.app.data.DeadlineType

object CalendarExporter {
    fun openInsertCalendarEvent(context: Context, item: DeadlineItem) {
        val endMs = item.deadlineMillis ?: (System.currentTimeMillis() + 3_600_000L)
        val startMs = (endMs - 1_800_000L).coerceAtLeast(System.currentTimeMillis())
        val prefix = when (item.type) {
            DeadlineType.WORK -> "[作业DDL]"
            DeadlineType.EXAM -> "[考试DDL]"
            DeadlineType.QUIZ -> "[测验DDL]"
            DeadlineType.BOOK_DUE -> "[还书DDL]"
        }
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, "$prefix ${item.title}")
            putExtra(
                CalendarContract.Events.DESCRIPTION,
                "课程：${item.courseName}\n状态：${item.statusText}\n截止：${item.deadlineText}"
            )
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
