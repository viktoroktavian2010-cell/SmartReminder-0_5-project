package ua.smartreminder
import java.time.*

/** Следующее повторение считается от исходного времени серии, а не от переноса. */
fun nextOccurrence(anchor: Long, after: Long, repeat: Int, zone: ZoneId): Long {
  require(repeat in 1..3)
  val start = Instant.ofEpochMilli(anchor).atZone(zone)
  var n = 0L
  while (true) {
    n++
    val x = when (repeat) { 1 -> start.plusDays(n); 2 -> start.plusWeeks(n); else -> start.plusMonths(n) }.toInstant().toEpochMilli()
    if (x > after) return x
  }
}
/** Сигнал действителен, только если его время действительно подошло (защита от дублей). */
fun isDue(nextAlarm: Long, now: Long) = nextAlarm != 0L && nextAlarm <= now + 5_000
fun nextNag(now: Long, minutes: Int) = if (minutes > 0) now + minutes * 60_000L else 0L

/** Время единственного сигнала: за lead дней, а если этот момент прошёл, то в срок. */
fun alarmFor(due: Long, lead: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
  val early = Instant.ofEpochMilli(due).atZone(zone).minusDays(lead.toLong()).toInstant().toEpochMilli()
  return if (early > now) early else due
}

/** Паузы перед тихими повторами, в минутах. После последнего уведомления прекращаются. */
val softDelays = listOf(5, 30, 60)
fun softNext(now: Long, shown: Int) = nextNag(now, softDelays.getOrElse(shown) { 0 })
