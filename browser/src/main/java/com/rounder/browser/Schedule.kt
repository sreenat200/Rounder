package com.rounder.browser

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/**
 * A page or an automation for later. [url] is empty for an automation.
 * [repeat] is once, daily, weekdays or weekly.
 */
class Task(val id: String, val name: String, val url: String, val automation: String, val at: LocalDateTime, val repeat: String, val on: Boolean = true) {

    /** The next time after [now], or null if there is none. */
    fun next(now: LocalDateTime): LocalDateTime? {
        if (!on) return null
        if (repeat == "once") return at.takeIf { it > now }
        var time = if (at > now) at else now.toLocalDate().atTime(at.toLocalTime())
        repeat(9) {
            val fits = when (repeat) {
                "weekdays" -> time.dayOfWeek !in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
                "weekly" -> time.dayOfWeek == at.dayOfWeek
                else -> true
            }
            if (fits && time > now && time >= at) return time
            time = time.plusDays(1)
        }
        return null
    }
}

/** Reminds the person at the chosen time. Android doesn't let an app open itself, so it is one tap on a notification. */
object Schedule {
    private fun file(context: Context) = AtomicFile(File(context.filesDir, "schedule"))

    fun all(context: Context = Browser.app): List<Task> = runCatching {
        val saved = JSONArray(String(file(context).readFully()))
        (0 until saved.length()).map { saved.getJSONObject(it) }.map {
            Task(it.getString("id"), it.getString("name"), it.getString("url"), it.getString("automation"), LocalDateTime.parse(it.getString("at")), it.getString("repeat"), it.getBoolean("on"))
        }
    }.getOrDefault(emptyList())

    private fun write(context: Context, tasks: List<Task>) {
        val json = JSONArray(tasks.map {
            JSONObject().put("id", it.id).put("name", it.name).put("url", it.url).put("automation", it.automation).put("at", it.at.toString()).put("repeat", it.repeat).put("on", it.on)
        })
        file(context).run {
            val out = startWrite()
            out.write(json.toString().toByteArray())
            finishWrite(out)
        }
    }

    fun save(task: Task) {
        write(Browser.app, all().filterNot { it.id == task.id } + task)
        set(Browser.app, task)
    }

    fun remove(task: Task) {
        write(Browser.app, all().filterNot { it.id == task.id })
        alarms(Browser.app).cancel(intent(Browser.app, task.id))
    }

    /** Alarms are forgotten when the phone restarts or the app is updated. */
    fun setAll(context: Context) = all(context).forEach { set(context, it) }

    private fun set(context: Context, task: Task) {
        val intent = intent(context, task.id)
        val next = task.next(LocalDateTime.now()) ?: return alarms(context).cancel(intent)
        alarms(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), intent)
    }

    fun due(context: Context, id: String) {
        val task = all(context).firstOrNull { it.id == id } ?: return
        val shown = Notification.Builder(context, Channel.SCHEDULE.make(context))
            .setSmallIcon(R.drawable.ic_schedule)
            .setContentTitle(task.name)
            .setContentText(if (task.url.isEmpty()) "Tap to run it" else "Tap to open " + siteOf(task.url))
            .setAutoCancel(true)
            .setContentIntent(openApp(context, "task", id.hashCode()) { putExtra("task", id) })
            .build()
        context.getSystemService(NotificationManager::class.java).notify(id, 3, shown)
        set(context, task)
    }

    fun run(id: String) {
        val task = all().firstOrNull { it.id == id } ?: return
        if (task.url.isNotEmpty()) Browser.tabs.open(task.url)
        else Automations.all.firstOrNull { it.id == task.automation }?.let(Automations::start) ?: Browser.ui?.say("That automation was removed, or is in another profile")
    }

    private fun alarms(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun intent(context: Context, id: String): PendingIntent =
        PendingIntent.getBroadcast(context, id.hashCode(), Intent(context, AlarmReceiver::class.java).putExtra("task", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val task = intent.getStringExtra("task")
        if (task != null) Schedule.due(context, task) else Schedule.setAll(context)
    }
}
