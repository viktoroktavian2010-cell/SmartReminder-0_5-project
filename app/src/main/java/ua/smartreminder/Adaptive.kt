package ua.smartreminder

import android.app.*
import android.content.*
import android.os.PowerManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*

/** Адаптивные подсказки. Журнал «тип|время» хранится только на телефоне, до 400 записей. */
object Adaptive {
  private fun store(c: Context) = c.getSharedPreferences("habits", Context.MODE_PRIVATE)
  private fun events(c: Context) = store(c).getString("log", "")!!.lines().filter { "|" in it }
  fun log(c: Context, type: String) = store(c).edit()
    .putString("log", (events(c) + "$type|${System.currentTimeMillis()}").takeLast(400).joinToString("\n")).apply()

  private val weights = mapOf("done" to 1.0, "accept" to 1.6, "open" to 0.2, "snooze" to -0.6, "later" to -0.8, "reject" to -1.0)

  /** Оценка каждого часа для данного дня недели: тот же день вдвое важнее, соседние часы наполовину. */
  fun scores(c: Context, day: DayOfWeek): DoubleArray {
    val result = DoubleArray(24)
    events(c).forEach {
      val (type, at) = it.split("|")
      val time = Instant.ofEpochMilli(at.toLong()).atZone(ZoneId.systemDefault())
      val w = (weights[type] ?: 0.0) * if (time.dayOfWeek == day) 2 else 1
      for (shift in -1..1) result[(time.hour + shift + 24) % 24] += if (shift == 0) w else w / 2
    }
    return result
  }

  fun enabled(c: Context) = store(c).getBoolean("on", false)
  private fun limit(c: Context) = store(c).getInt("mode", 1) + 1
  private fun quiet(c: Context, hour: Int): Boolean {
    val from = store(c).getInt("from", 22); val to = store(c).getInt("to", 8)
    return if (from > to) hour >= from || hour < to else hour in from until to
  }

  /** Лучший час: по привычкам, а пока данных мало, 10:00 или 18:00. */
  private fun best(c: Context, date: LocalDate, after: Int): Int? {
    val s = scores(c, date.dayOfWeek)
    val free = (after..23).filter { !quiet(c, it) }
    val top = free.maxByOrNull { s[it] } ?: return null
    return if (s[top] >= 2) top else free.firstOrNull { it == 10 || it == 18 }
  }

  private fun intent(c: Context, action: String, task: Int = 0) = PendingIntent.getBroadcast(c, -100,
    Intent(c, AlarmReceiver::class.java).setAction(action).putExtra("id", task),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

  /** Один неточный будильник на следующее окно; он щадит батарею и переживает Doze. */
  fun plan(c: Context) {
    val am = c.getSystemService(AlarmManager::class.java)
    am.cancel(intent(c, "adaptive"))
    if (!enabled(c)) return
    val now = ZonedDateTime.now()
    var date = now.toLocalDate()
    var hour = best(c, date, now.hour + 1)
    if (hour == null) { date = date.plusDays(1); hour = best(c, date, 0) ?: return }
    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, date.atTime(hour, 0).atZone(now.zone).toInstant().toEpochMilli(), intent(c, "adaptive"))
  }

  private suspend fun candidates(c: Context) = Db.dao(c).active()
    .filter { it.repeat == 0 && it.lead == 0 && (it.dueAt < System.currentTimeMillis() || it.priority > 0) }
    .sortedWith(compareByDescending<Task> { it.priority }.thenBy { it.dueAt })

  private suspend fun show(c: Context) {
    val p = store(c); val now = System.currentTimeMillis(); val today = LocalDate.now().toString()
    val sent = if (p.getString("day", "") == today) p.getInt("sent", 0) else 0
    val nm = c.getSystemService(NotificationManager::class.java)
    if (!enabled(c) || quiet(c, LocalTime.now().hour) || sent >= limit(c) || now - p.getLong("last", 0) < 3 * 3_600_000 ||
      now < p.getLong("pause", 0) || p.getString("skip", "") == today ||
      nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL ||
      c.getSystemService(PowerManager::class.java).isPowerSaveMode) return
    val list = candidates(c)
    val t = list.firstOrNull() ?: return
    applyLanguage(c)
    nm.createNotificationChannel(NotificationChannel("adaptive", tr("Умные подсказки"), NotificationManager.IMPORTANCE_LOW))
    val digest = sent == 0 && LocalTime.now().hour < 12 && list.size > 1
    val text = if (digest) list.take(3).joinToString(", ") { it.title } else tr("Похоже, сейчас удобное окно для «%s»", t.title)
    fun action(label: String, a: String) = Notification.Action.Builder(null, tr(label), intent(c, a, t.id)).build()
    nm.notify(-100, Notification.Builder(c, "adaptive").setSmallIcon(R.drawable.ic_bell)
      .setContentTitle(tr(if (digest) "Главное на сегодня" else "Мягкая подсказка"))
      .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
      .setDeleteIntent(intent(c, "a_later", t.id))
      .addAction(action("Поставить в это окно", "a_accept"))
      .addAction(action("Позже", "a_later")).addAction(action("Не сегодня", "a_skip")).build())
    p.edit().putString("day", today).putInt("sent", sent + 1).putLong("last", now).apply()
  }

  suspend fun handle(c: Context, action: String, task: Int) {
    val p = store(c)
    if (action != "adaptive") c.getSystemService(NotificationManager::class.java).cancel(-100)
    when (action) {
      "adaptive" -> show(c)
      "a_accept" -> { log(c, "accept"); p.edit().putInt("rejects", 0).apply(); Reminders.snooze(c, task, System.currentTimeMillis() + 15 * 60_000) }
      "a_later" -> {
        log(c, "reject")
        val n = p.getInt("rejects", 0) + 1
        // три отказа подряд: пауза на три дня
        p.edit().putInt("rejects", n % 3).putLong("pause", if (n >= 3) System.currentTimeMillis() + 3 * 86_400_000L else 0).apply()
      }
      "a_skip" -> p.edit().putString("skip", LocalDate.now().toString()).apply()
    }
    plan(c)
  }

  @Composable fun Settings() {
    val c = LocalContext.current; val p = store(c)
    var on by remember { mutableStateOf(enabled(c)) }
    var mode by remember { mutableIntStateOf(p.getInt("mode", 1)) }
    var from by remember { mutableIntStateOf(p.getInt("from", 22)) }
    var to by remember { mutableIntStateOf(p.getInt("to", 8)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(tr("Умные подсказки"), Modifier.weight(1f), MaterialTheme.colorScheme.primary)
      Switch(on, { on = it; p.edit().putBoolean("on", it).apply(); plan(c) })
    }
    if (!on) return
    Pick(listOf(tr("Тихий"), tr("Сбалансированный"), tr("Активный")), mode, 1) { mode = it; p.edit().putInt("mode", it).apply() }
    Text(tr("Тихие часы: с %s:00 до %s:00", from, to))
    Row {
      TextButton({ from = (from + 1) % 24; p.edit().putInt("from", from).apply(); plan(c) }) { Text(tr("Начало +1 ч")) }
      TextButton({ to = (to + 1) % 24; p.edit().putInt("to", to).apply(); plan(c) }) { Text(tr("Конец +1 ч")) }
    }
  }

  /** Карточка с причиной рекомендации. */
  @Composable fun Card() {
    val c = LocalContext.current
    if (!enabled(c)) return
    val s = scores(c, LocalDate.now().dayOfWeek)
    val top = (0..23).filter { !quiet(c, it) }.maxByOrNull { s[it] } ?: return
    Column(Modifier.fillMaxWidth().glass().padding(14.dp)) {
      Text(tr("Ваше удобное окно"), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
      Text(if (s[top] >= 2) tr("Вы часто закрываете задачи с %s:00 до %s:00", top, top + 1) else tr("Пока изучаю ваши привычки"))
    }
  }
}
