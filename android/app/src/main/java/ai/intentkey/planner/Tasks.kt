package ai.intentkey.planner

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.PlannedTask
import ai.intentkey.core.planner.Planner
import ai.intentkey.core.planner.Task
import ai.intentkey.data.PrivateDataRepository
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.UUID

/**
 * Planner tasks with their reminders: every change goes through here so the alarm for a task
 * always matches what is saved. Tasks and reminders stay on this phone.
 */
class TaskService(private val context: Context, private val data: PrivateDataRepository) {

    val tasks: List<Task> get() = data.current.tasks

    suspend fun save(task: Task) {
        data.saveTasks(listOf(task))
        Reminders.update(context, task)
    }

    /** Adds suggested tasks (from the assistant, the planner or the keyboard); returns what was added. */
    suspend fun addPlanned(planned: List<PlannedTask>, remind: Boolean = true): List<Task> {
        val now = System.currentTimeMillis()
        val added = planned.map { Planner.fromPlanned(it, UUID.randomUUID().toString(), now, remind) }
        data.saveTasks(added)
        added.forEach { Reminders.update(context, it) }
        return added
    }

    suspend fun setDone(id: String, done: Boolean) {
        val task = tasks.firstOrNull { it.id == id } ?: return
        save(task.copy(done = done))
    }

    suspend fun delete(id: String) {
        data.deleteTask(id)
        Reminders.cancel(context, id)
    }

    fun newId(): String = UUID.randomUUID().toString()
}

/** Task reminders as notifications, scheduled with AlarmManager (no exact-alarm permission needed). */
object Reminders {
    const val CHANNEL = "reminders"
    private const val EXTRA_ID = "task_id"
    private const val EXTRA_TITLE = "title"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.reminders_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.reminders_channel_desc)
            },
        )
    }

    /** Whether notifications can be shown; Android 13+ asks the user first. */
    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Schedules, moves or cancels the reminder for [task] to match it. */
    fun update(context: Context, task: Task) {
        val at = Planner.reminderAt(task, ZoneId.systemDefault(), System.currentTimeMillis())
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent(context, task.id, task.title)
        if (at == null) {
            alarms.cancel(pending)
            return
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    fun cancel(context: Context, id: String) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context, id, ""))
    }

    fun rescheduleAll(context: Context, tasks: List<Task>) = tasks.forEach { update(context, it) }

    private fun pendingIntent(context: Context, id: String, title: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_TITLE, title)
        return PendingIntent.getBroadcast(context, id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    internal fun show(context: Context, id: String, title: String) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val open = Intent(context, ai.intentkey.ui.MainActivity::class.java)
            .putExtra(ai.intentkey.ui.MainActivity.EXTRA_DESTINATION, ai.intentkey.ui.Routes.CALENDAR)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val content = PendingIntent.getActivity(context, id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_intentkey_glyph)
            .setContentTitle(title.ifBlank { context.getString(R.string.reminders_default_title) })
            .setContentText(context.getString(R.string.reminders_body))
            .setContentIntent(content)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id.hashCode(), notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post.
        }
    }

    internal fun idOf(intent: Intent) = intent.getStringExtra(EXTRA_ID)
    internal fun titleOf(intent: Intent) = intent.getStringExtra(EXTRA_TITLE).orEmpty()
}

/** Shows a task's reminder unless it was finished or deleted since it was scheduled. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = Reminders.idOf(intent) ?: return
        val pending = goAsync()
        val graph = context.appGraph
        graph.scope.launch {
            try {
                val task = graph.privateData.state.filterNotNull().first().tasks.firstOrNull { it.id == id }
                if (task != null && !task.done) Reminders.show(context, id, task.title.ifBlank { Reminders.titleOf(intent) })
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarms are cleared when the phone restarts; set them again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        val graph = context.appGraph
        graph.scope.launch {
            try {
                Reminders.rescheduleAll(context, graph.privateData.state.filterNotNull().first().tasks)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Opens the phone's calendar app with the task filled in; nothing is added until the user saves it there. */
fun addToPhoneCalendar(context: Context, task: Task): Boolean {
    val date = task.localDate
    val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, task.title)
        .putExtra(CalendarContract.Events.DESCRIPTION, task.notes)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (date != null) {
        val zone = ZoneId.systemDefault()
        val time = task.localTime
        if (time != null) {
            val start = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
            intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 60 * 60 * 1000)
        } else {
            intent.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, date.atStartOfDay(zone).toInstant().toEpochMilli())
        }
    }
    return runCatching { context.startActivity(intent) }.isSuccess
}
