package ua.smartreminder
import java.time.*
import org.junit.Test
import org.junit.Assert.*

class TodayTest {
  private val z = ZoneId.of("Europe/Kyiv")
  private fun at(d: Int, h: Int) = ZonedDateTime.of(2026, 12, d, h, 0, 0, 0, z).toInstant().toEpochMilli()
  @Test fun queries() {
    listOf("Планы на сегодня", "дела на сегодня", "задачи на сегодня", "график", "что у меня сегодня?").forEach { assertTrue(it, isTodayQuery(it)) }
    assertFalse(isTodayQuery("сдать график сегодня в пять"))
  }
  @Test fun summary() {
    val list = listOf(Task(title = "Обед", category = 5, dueAt = at(29, 13)),
      Task(title = "Отчёт", category = 5, dueAt = at(29, 17), priority = 2),
      Task(title = "Завтрашнее", category = 5, dueAt = at(30, 9)),
      Task(title = "Готовое", category = 5, dueAt = at(29, 9), done = true))
    assertEquals("На сегодня 2 дела. 17:00, Отчёт. 13:00, Обед.", todaySummary(list, at(29, 8), z))
    assertEquals("На сегодня дел нет.", todaySummary(emptyList(), at(29, 8), z))
  }
}
