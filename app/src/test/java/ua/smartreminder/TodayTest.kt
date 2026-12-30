package ua.smartreminder
import java.time.*
import org.junit.Test
import org.junit.Assert.*

class TodayTest {
  private val z = ZoneId.of("Europe/Kyiv")
  private val today = LocalDate.of(2026, 12, 29)
  private fun at(d: Int, h: Int) = ZonedDateTime.of(2026, 12, d, h, 0, 0, 0, z).toInstant().toEpochMilli()
  private fun q(s: String) = parseQuery(s, today)!!
  @Test fun queries() {
    listOf("Планы на сегодня", "дела на 3 дня", "задачи на неделю", "график", "что у меня завтра?", "какая погода", "будет ли дождь завтра")
      .forEach { assertNotNull(it, parseQuery(it, today)) }
    listOf("сдать график сегодня в пять", "купить зонт завтра", "дела завтра в 5").forEach { assertNull(it, parseQuery(it, today)) }
    assertEquals(3, q("планы на три дня").days)
    assertEquals(LocalDate.of(2027, 1, 4), q("планы на следующей неделе").from)
  }
  @Test fun periodGroupedByDay() {
    val tasks = listOf(Task(title = "Отчёт", category = 5, dueAt = at(30, 17)),
      Task(title = "Зарядка", category = 5, dueAt = at(29, 9), repeat = 1))
    val w = Weather(2, 0.0, 3, mapOf(today to Sky(0, 4, 10, 3)))
    assertEquals("Всего 3 дела. Сегодня: 1 дело. 9:00, Зарядка. Погода: от 0 до 4 градусов, пасмурно, вероятность осадков 10%. " +
      "Завтра: 2 дела. 9:00, Зарядка. 17:00, Отчёт.", answer(q("дела на 2 дня"), tasks, w, at(29, 8), z))
  }
  @Test fun weatherNow() = assertEquals("Сейчас 2 градуса, пасмурно, осадков нет.",
    answer(q("какая погода"), emptyList(), Weather(2, 0.0, 3, emptyMap()), at(29, 8), z))
  @Test fun weatherQuestionsDoNotBecomeTasks() {
    listOf("ru" to "какая погода в пятницу", "ru" to "скажи мне погоду", "ru" to "какая погода на выходных", "ru" to "какая погода в Одессе",
      "uk" to "яка погода сьогодні", "uk" to "чи буде дощ у п'ятницю", "uk" to "що у мене завтра",
      "en" to "what's the weather like today", "en" to "will it rain on Friday", "en" to "what do I have tomorrow")
      .forEach { (lang, s) -> assertNotNull(s, parseQuery(s, today, lang)) }
    listOf("ru" to "купить зонт завтра", "uk" to "купити парасолю завтра", "en" to "buy an umbrella tomorrow", "en" to "call mom on Friday")
      .forEach { (lang, s) -> assertNull(s, parseQuery(s, today, lang)) }
    assertEquals(LocalDate.of(2027, 1, 1), q("какая погода в пятницу").from)
    assertEquals(LocalDate.of(2027, 1, 2), q("какая погода на выходных").from)
  }
  @Test fun answersInTheAppLanguage() {
    val w = Weather(2, 0.0, 3, emptyMap())
    assertEquals("Зараз 2 градуси, хмарно, опадів немає.", answer(parseQuery("яка погода", today, "uk")!!, emptyList(), w, at(29, 8), z, "uk"))
    assertEquals("Now 2 degrees, overcast, no precipitation.", answer(parseQuery("what's the weather", today, "en")!!, emptyList(), w, at(29, 8), z, "en"))
  }
}
