package ai.intentkey.core.planner

import ai.intentkey.core.action.PlannedTask
import ai.intentkey.core.action.ScheduleItem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters

@Serializable
enum class TaskCategory {
    @SerialName("personal") PERSONAL,
    @SerialName("work") WORK,
}

/**
 * A planner task kept on this phone. [date] is an ISO date (null: no day yet, shown under "Someday"),
 * [time] a 24-hour HH:mm (null: any time that day).
 */
@Serializable
data class Task(
    val id: String,
    val title: String,
    val date: String? = null,
    val time: String? = null,
    val notes: String = "",
    val category: TaskCategory = TaskCategory.PERSONAL,
    val done: Boolean = false,
    /** Notify at [time] on [date]; only meaningful when both are set. */
    val remind: Boolean = false,
    val createdAtMillis: Long = 0,
) {
    val localDate: LocalDate? get() = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val localTime: LocalTime? get() = time?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
}

data class DayStats(val total: Int, val done: Int) {
    val left: Int get() = total - done
    /** 0..1, for the progress ring. */
    val progress: Float get() = if (total == 0) 0f else done.toFloat() / total
}

/** Pure planning logic for Home, Calendar, the assistant and reminders. */
object Planner {

    /** Tasks on [day], timed ones in time order after any-time ones, finished ones last. */
    fun forDay(tasks: List<Task>, day: LocalDate, category: TaskCategory? = null): List<Task> =
        tasks.filter { it.localDate == day && (category == null || it.category == category) }
            .sortedWith(compareBy<Task> { it.done }.thenBy { it.localTime != null }.thenBy { it.localTime }.thenBy { it.createdAtMillis })

    /** Tasks with no day, newest first. */
    fun someday(tasks: List<Task>): List<Task> = tasks.filter { it.localDate == null }.sortedByDescending { it.createdAtMillis }

    fun stats(tasks: List<Task>): DayStats = DayStats(tasks.size, tasks.count { it.done })

    /** The week (Sunday first, as in Nepal and India) that contains [day]. */
    fun week(day: LocalDate): List<LocalDate> {
        val start = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        return (0L until 7L).map { start.plusDays(it) }
    }

    fun daysWithTasks(tasks: List<Task>, days: List<LocalDate>): Set<LocalDate> {
        val wanted = days.toSet()
        return tasks.mapNotNull { it.localDate }.filter { it in wanted }.toSet()
    }

    /**
     * What the assistant may see to plan around: titles, days and times of open and done tasks from
     * yesterday through the next [days] days. Notes never leave the phone.
     */
    fun schedule(tasks: List<Task>, today: LocalDate, days: Long = 14, limit: Int = 60): List<ScheduleItem> =
        tasks.filter { t -> t.localDate?.let { !it.isBefore(today.minusDays(1)) && !it.isAfter(today.plusDays(days)) } == true }
            .sortedWith(compareBy<Task> { it.localDate }.thenBy { it.localTime })
            .take(limit)
            .map { ScheduleItem(it.title.take(120), it.date!!, it.time, it.done) }

    /** A suggested task as a planner task; invalid dates or times are dropped rather than guessed. */
    fun fromPlanned(planned: PlannedTask, id: String, nowMillis: Long, remind: Boolean = true): Task {
        val date = planned.date?.takeIf { isDate(it) }
        val time = planned.time?.takeIf { isTime(it) }
        return Task(
            id = id,
            title = planned.title.trim().take(120).ifEmpty { "Task" },
            date = date,
            time = time,
            notes = planned.notes.take(300),
            category = if (planned.category == "work") TaskCategory.WORK else TaskCategory.PERSONAL,
            remind = remind && date != null && time != null,
            createdAtMillis = nowMillis,
        )
    }

    /** When to notify for [task] in [zone], or null when it has no reminder, is done or is in the past. */
    fun reminderAt(task: Task, zone: ZoneId, nowMillis: Long): Long? {
        if (!task.remind || task.done) return null
        val date = task.localDate ?: return null
        val time = task.localTime ?: return null
        val at = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
        return at.takeIf { it > nowMillis }
    }

    fun isDate(value: String): Boolean = try {
        LocalDate.parse(value); value.length == 10
    } catch (_: DateTimeParseException) {
        false
    }

    fun isTime(value: String): Boolean = Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(value)
}
