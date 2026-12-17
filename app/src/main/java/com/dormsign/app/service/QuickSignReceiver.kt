package com.dormsign.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dormsign.app.DormSignApp
import com.dormsign.app.core.protocol.SignActivityInfo
import com.dormsign.app.core.protocol.SignType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class QuickSignReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_QUICK_SIGN = "com.dormsign.app.ACTION_QUICK_SIGN"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_QUICK_SIGN) return
        val activeId = intent.getLongExtra(NotificationHelper.EXTRA_ACTIVE_ID, 0L)
        if (activeId <= 0L) return
        val classId = intent.getIntExtra(NotificationHelper.EXTRA_CLASS_ID, 0)
        val courseId = intent.getLongExtra(NotificationHelper.EXTRA_COURSE_ID, 0L)
        val courseName = intent.getStringExtra(NotificationHelper.EXTRA_COURSE_NAME).orEmpty().ifBlank { "课程签到" }

        val pendingResult = goAsync()
        val app = context.applicationContext as DormSignApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val activity = SignActivityInfo(
                    activeId = activeId,
                    classId = classId,
                    courseId = courseId,
                    courseName = courseName,
                    title = "一键签到",
                    signType = SignType.UNKNOWN,
                    startTime = System.currentTimeMillis(),
                    endTime = null,
                    status = 1,
                    userStatus = 0,
                    extContent = ""
                )
                app.autoSignCoordinator.handleDiscoveredSign(activity, forceExecute = true)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
