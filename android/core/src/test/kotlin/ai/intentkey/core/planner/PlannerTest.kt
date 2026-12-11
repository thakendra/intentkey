package ai.intentkey.core.planner

import ai.intentkey.core.action.PlannedTask
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlannerTest {
    private val today = LocalDate.of(2026, 10, 24) // a Saturday
    private fun task(id: String, date: String?, time: String? = null, done: Boolean = false, category: TaskCategory = TaskCategory.PERSONAL, created: Long = 0) =
        Task(id, id, date, time, category = category, done = done, createdAtMillis = created)

    @Test
    fun `a day lists any-time tasks, then timed ones in order, finished ones last`() {
        val tasks = listOf(
            task("lunch", "2026-10-24", "13:00"),
            task("gym", "2026-10-24", "07:30", done = true),
            task("call", "2026-10-24"),
            task("breakfast", "2026-10-24", "09:30"),
            task("tomorrow", "2026-10-25", "08:00"),
            task("someday", null),
        )
        assertEquals(listOf("call", "breakfast", "lunch", "gym"), Planner.forDay(tasks, today).map { it.id })
        assertEquals(DayStats(4, 1), Planner.stats(Planner.forDay(tasks, today)))
        assertEquals(0.25f, Planner.stats(Planner.forDay(tasks, today)).progress)
        assertEquals(listOf("someday"), Planner.someday(tasks).map { it.id })
    }

    @Test
    fun `work and personal filters keep only their tasks`() {
        val tasks = listOf(task("report", "2026-10-24", category = TaskCategory.WORK), task("milk", "2026-10-24"))
        assertEquals(listOf("report"), Planner.forDay(tasks, today, TaskCategory.WORK).map { it.id })
        assertEquals(listOf("milk"), Planner.forDay(tasks, today, TaskCategory.PERSONAL).map { it.id })
    }

    @Test
    fun `weeks start on Sunday and mark days that have tasks`() {
        val week = Planner.week(today)
        assertEquals(LocalDate.of(2026, 10, 18), week.first())
        assertEquals(today, week.last())
        assertEquals(setOf(today), Planner.daysWithTasks(listOf(task("a", "2026-10-24"), task("b", "2026-11-02")), week))
    }

    @Test
    fun `the assistant sees titles and times nearby, never notes`() {
        val tasks = listOf(
            task("old", "2026-10-01"),
            task("gym", "2026-10-25", "07:30").copy(notes = "private"),
            task("yesterday", "2026-10-23"),
            task("far", "2026-12-01"),
            task("someday", null),
        )
        val schedule = Planner.schedule(tasks, today)
        assertEquals(listOf("yesterday", "gym"), schedule.map { it.title })
        assertEquals("07:30", schedule[1].time)
    }

    @Test
    fun `suggested tasks become planner tasks with reminders only when they have a day and time`() {
        val timed = Planner.fromPlanned(PlannedTask("Call Ram", "2026-10-25", "15:00", category = "work"), "1", 5)
        assertEquals(TaskCategory.WORK, timed.category)
        assertTrue(timed.remind)
        val loose = Planner.fromPlanned(PlannedTask("Buy milk", "tomorrow", "3pm"), "2", 5)
        assertNull(loose.date)
        assertNull(loose.time)
        assertFalse(loose.remind)
    }

    @Test
    fun `reminders fire at the task time, never in the past or for finished tasks`() {
        val zone = ZoneId.of("Asia/Kathmandu")
        val t = task("call", "2026-10-25", "15:00").copy(remind = true)
        val at = Planner.reminderAt(t, zone, 0)!!
        assertEquals(LocalDate.of(2026, 10, 25).atTime(15, 0).atZone(zone).toInstant().toEpochMilli(), at)
        assertNull(Planner.reminderAt(t, zone, at + 1))
        assertNull(Planner.reminderAt(t.copy(done = true), zone, 0))
        assertNull(Planner.reminderAt(t.copy(remind = false), zone, 0))
    }
}
