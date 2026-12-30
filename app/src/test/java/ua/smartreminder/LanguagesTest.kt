package ua.smartreminder

import java.time.*
import org.junit.Assert.assertEquals
import org.junit.Test

class LanguagesTest {
  private val z = ZoneId.of("Europe/Kyiv")
  private val now = ZonedDateTime.of(2026, 12, 30, 12, 0, 0, 0, z) // среда
  private fun local(millis: Long) = Instant.ofEpochMilli(millis).atZone(z).toLocalDateTime()
  private fun check(lang: String, phrase: String, title: String, due: LocalDateTime) {
    val t = parseVoice(phrase, now, lang)
    assertEquals(phrase, title, t.title)
    assertEquals(phrase, due, local(t.dueAt))
    assertEquals(phrase, t.dueAt, t.nextAlarm)
  }
  private fun jan(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2027, 1, day, hour, minute)
  private fun dec(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, 12, day, hour, minute)

  @Test fun ukrainian() {
    check("uk", "Нагадай мені подзвонити мамі завтра о п'ятій", "Подзвонити мамі", dec(31, 17))
    check("uk", "зустріч у п’ятницю о 15", "Зустріч", jan(1, 15))
    check("uk", "сплатити рахунок 5 січня о десятій ранку", "Сплатити рахунок", jan(5, 10))
    check("uk", "перевірити духовку через дві години", "Перевірити духовку", dec(30, 14))
    check("uk", "вечеря сьогодні о сьомій тридцять", "Вечеря", dec(30, 19, 30))
  }
  @Test fun english() {
    check("en", "Remind me to call mom tomorrow at five", "Call mom", dec(31, 17))
    check("en", "meeting on Friday at 3 p.m.", "Meeting", jan(1, 15))
    check("en", "pay the bill January 5th at 10 am", "Pay the bill", jan(5, 10))
    check("en", "check the oven in two hours", "Check the oven", dec(30, 14))
    check("en", "run the day after tomorrow at seven thirty am", "Run", jan(1, 7, 30))
  }
  @Test fun unclearPhrasesAreNotSavedSilently() {
    listOf("uk" to "тренування щосереди по середах о 19", "uk" to "що у мене завтра", "uk" to "лікар 15 числа о 12",
      "en" to "gym every Monday at 7", "en" to "what do I have tomorrow", "en" to "dentist next week on Friday")
      .forEach { (lang, phrase) -> assertEquals(phrase, 0L, parseVoice(phrase, now, lang).nextAlarm) }
  }
  @Test fun asksWhichDay() {
    fun dates(lang: String, phrase: String) = voiceChoices(phrase, now, lang).map { local(it.dueAt) }
    assertEquals(listOf(jan(1, 15), jan(8, 15)), dates("ru", "встреча в следующую пятницу в 15"))
    assertEquals(listOf(jan(1, 15), jan(8, 15)), dates("uk", "зустріч у наступну п'ятницю о 15"))
    assertEquals(listOf(jan(1, 15), jan(8, 15)), dates("en", "meeting next Friday at 3 pm"))
    assertEquals(listOf(jan(2, 11), jan(3, 11)), dates("ru", "уборка на выходных в 11"))
    assertEquals(listOf(jan(2, 9), jan(3, 9)), dates("en", "cleaning this weekend"))
    assertEquals(emptyList<LocalDateTime>(), dates("ru", "встреча в пятницу в 15"))
  }
}
