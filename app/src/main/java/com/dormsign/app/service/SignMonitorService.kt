package com.dormsign.app.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.dormsign.app.DormSignApp
import com.dormsign.app.core.im.ChaoxingImManager
import com.dormsign.app.core.im.ImEvent
import com.dormsign.app.core.protocol.CourseAndLessonApi
import com.dormsign.app.core.protocol.CourseInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SignMonitorService : Service() {
    companion object {
        fun start(context: Context) {
            val intent = Intent(context, SignMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SignMonitorService::class.java))
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var imJob: Job? = null
    private var pollJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as DormSignApp
        NotificationHelper.ensureChannels(this)
        val statusText = buildStatusText(app)
        val notification = NotificationHelper.buildMonitorNotification(this, statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NotificationHelper.NOTIF_ID_MONITOR,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NotificationHelper.NOTIF_ID_MONITOR, notification)
        }

        serviceScope.launch {
            app.store.update { it.copy(monitorSettings = it.monitorSettings.copy(isMonitorRunning = true)) }
        }
        startEngines(app)
        return START_STICKY
    }

    private fun startEngines(app: DormSignApp) {
        imJob?.cancel()
        pollJob?.cancel()

        val settings = app.store.current.monitorSettings
        if (settings.enableImMonitor) {
            imJob = serviceScope.launch {
                val primary = app.store.current.primaryAccount ?: return@launch
                if (primary.uid > 0 && primary.imPassword.isNotBlank()) {
                    runCatching {
                        ChaoxingImManager.login(this@SignMonitorService, primary.uid, primary.imPassword)
                    }.onFailure { err ->
                        NotificationHelper.notifySignResult(
                            this@SignMonitorService,
                            "环信实时监听启动失败",
                            "${err.message ?: "未知错误"}，当前由课表时段轮询兜底",
                            1998
                        )
                    }
                }
                ChaoxingImManager.events.collect { event ->
                    when (event) {
                        is ImEvent.SignArrived -> {
                            runCatching { app.autoSignCoordinator.handleDiscoveredSign(event.activity) }
                        }

                        is ImEvent.KickedOffline -> {
                            updateForegroundText("环信被挤下线 · 课表轮询兜底中")
                            NotificationHelper.notifySignResult(
                                this@SignMonitorService,
                                "环信监听被另一端挤下线",
                                event.reason,
                                1999
                            )
                        }
                    }
                }
            }
        } else {
            ChaoxingImManager.logout()
        }

        if (settings.enableLessonPolling) {
            pollJob = serviceScope.launch {
                var cachedCourses: List<CourseInfo> = emptyList()
                var lastCourseFetch = 0L

                while (isActive) {
                    runCatching {
                        val session = app.clientManager.getPrimarySession()
                        if (session != null) {
                            val now = System.currentTimeMillis()
                            if (cachedCourses.isEmpty() || now - lastCourseFetch > 30 * 60_000L) {
                                cachedCourses = CourseAndLessonApi.getCourses(session)
                                lastCourseFetch = now
                            }
                            var schedule = app.store.current.lessonSchedule
                            if (schedule.lessons.isEmpty() || now - schedule.lastFetchTime > 3 * 86_400_000L) {
                                runCatching {
                                    schedule = CourseAndLessonApi.fetchLessonSchedule(session)
                                    app.store.update { it.copy(lessonSchedule = schedule) }
                                }
                            }
                            val currentLessons = CourseAndLessonApi.getCurrentLessons(schedule)
                            val targetCourses = CourseAndLessonApi.matchCoursesForLessons(currentLessons, cachedCourses)
                                .ifEmpty {
                                    val pinned = app.store.current.pinnedClassIds.toSet()
                                    cachedCourses.filter { it.classId in pinned }
                                }

                            for (course in targetCourses) {
                                val activities = CourseAndLessonApi.getCourseActivities(session, course)
                                activities.signActivities
                                    .filter { it.isOngoing && !it.isSignedBySelf }
                                    .forEach { signAct ->
                                        app.autoSignCoordinator.handleDiscoveredSign(signAct)
                                    }
                                delay(250L)
                            }
                        }
                    }
                    val intervalSec = app.store.current.monitorSettings.pollIntervalSeconds.coerceIn(10, 120)
                    delay(intervalSec * 1000L)
                }
            }
        }
    }

    private fun buildStatusText(app: DormSignApp): String {
        val s = app.store.current.monitorSettings
        val parts = mutableListOf<String>()
        if (s.enableImMonitor) parts += "环信实时推送"
        if (s.enableLessonPolling) parts += "课表轮询(${s.pollIntervalSeconds}s)"
        val mode = if (s.enableAutoSign) "自动签到" else "通知一键签"
        return "${parts.joinToString(" + ").ifBlank { "待机" }} · $mode"
    }

    private fun updateForegroundText(text: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(
            NotificationHelper.NOTIF_ID_MONITOR,
            NotificationHelper.buildMonitorNotification(this, text)
        )
    }

    override fun onDestroy() {
        val app = application as DormSignApp
        imJob?.cancel()
        pollJob?.cancel()
        ChaoxingImManager.logout()
        CoroutineScope(Dispatchers.IO).launch {
            app.store.update { it.copy(monitorSettings = it.monitorSettings.copy(isMonitorRunning = false)) }
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
