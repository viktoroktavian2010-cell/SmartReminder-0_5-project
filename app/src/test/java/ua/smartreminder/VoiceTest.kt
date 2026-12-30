package ua.smartreminder
import java.time.*
import org.junit.Test
import org.junit.Assert.assertEquals

class VoiceTest {
  private val z = ZoneId.of("Europe/Kyiv")
  private val now = ZonedDateTime.of(2026, 12, 29, 12, 0, 0, 0, z)
  private fun check(phrase: String, title: String, d: Int, h: Int, m: Int = 0) {
    val t = parseVoice(phrase, now)
    assertEquals(title, t.title)
    assertEquals(ZonedDateTime.of(2026, 12, d, h, m, 0, 0, z).toInstant().toEpochMilli(), t.dueAt)
  }
  @Test fun tomorrowAtFive() = check("Позвонить маме завтра в пять", "Позвонить маме", 30, 17)
  @Test fun morning() = check("пробежка завтра в пять утра", "Пробежка", 30, 5)
  @Test fun halfPast() = check("ужин сегодня в семь тридцать", "Ужин", 29, 19, 30)
  @Test fun inTwoHours() = check("проверить духовку через два часа", "Проверить духовку", 29, 14)
  private fun at(phrase: String) = Instant.ofEpochMilli(parseVoice(phrase, now).dueAt).atZone(z).toLocalDateTime()
  @Test fun weekday() = assertEquals(LocalDateTime.of(2027, 1, 1, 15, 0), at("встреча в пятницу в 15"))
  @Test fun sameWeekdayPassed() = assertEquals(LocalDateTime.of(2027, 1, 5, 10, 0), at("отчет во вторник в 10"))
  @Test fun monthDate() = assertEquals(LocalDateTime.of(2027, 1, 5, 10, 0), at("оплатить счет 5 января в 10"))
  @Test fun unclearGoesToDraft() = listOf("встреча в следующую пятницу в 15", "сдать отчет пятого января в 10",
    "оплата 31 апреля в 10", "позвонить 15 числа в 12", "встреча завтра в пятницу в 15", "врач 05.01 в 10",
    "сдать отчет к пятнице в 10", "тренировка по средам в 19", "уборка каждую субботу в 11")
    .forEach { assertEquals(it, 0L, parseVoice(it, now).nextAlarm) }
  @Test fun weekdayWithoutTime() = assertEquals(LocalDateTime.of(2026, 12, 30, 9, 0), at("купить цветы в среду"))
  @Test fun compound() = check("отбой сегодня в двадцать два", "Отбой", 29, 22)
}
