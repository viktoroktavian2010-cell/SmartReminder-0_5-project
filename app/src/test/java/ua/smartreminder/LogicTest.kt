package ua.smartreminder
import java.time.*
import org.junit.Test
import org.junit.Assert.assertEquals

class LogicTest {
  private val z = ZoneId.of("Europe/Kyiv")
  private fun at(m: Int, d: Int, h: Int = 10) = ZonedDateTime.of(2027, m, d, h, 0, 0, 0, z).toInstant().toEpochMilli()
  @Test fun dailyKeepsOriginalTime() = assertEquals(at(1, 3), nextOccurrence(at(1, 1), at(1, 2, 15), 1, z))
  @Test fun weekly() = assertEquals(at(1, 8), nextOccurrence(at(1, 1), at(1, 1), 2, z))
  @Test fun monthEndDoesNotDrift() = assertEquals(at(3, 31), nextOccurrence(at(1, 31), at(2, 28), 3, z))
  @Test fun dstKeepsLocalTime() = assertEquals(at(3, 28), nextOccurrence(at(3, 27), at(3, 27), 1, z))
  @Test fun duplicateIgnored() = assertEquals(false, isDue(nextNag(1_000, 30), 1_000))
  @Test fun nagAfter30Minutes() = assertEquals(true, isDue(nextNag(0, 30), 1_800_000))
  @Test fun nagOff() = assertEquals(false, isDue(nextNag(0, 0), 1_800_000))
}
class LeadTest {
  private val z = java.time.ZoneId.of("UTC")
  @org.junit.Test fun dayBefore() = org.junit.Assert.assertEquals(86_400_000L, alarmFor(172_800_000, 1, 0, z))
  @org.junit.Test fun tooClose() = org.junit.Assert.assertEquals(3_600_000L, alarmFor(3_600_000, 1, 0, z))
}
