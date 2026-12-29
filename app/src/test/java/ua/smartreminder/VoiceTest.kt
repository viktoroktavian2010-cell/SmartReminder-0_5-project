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
  @Test fun compound() = check("отбой сегодня в двадцать два", "Отбой", 29, 22)
}
