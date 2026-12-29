package ua.smartreminder

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

const val DAY_LIMIT = 5

class Tip(val key: String, val text: String, val action: String, val task: Task, val moveTo: Long = 0, val repeat: Int = 0)

private fun local(t: Long, zone: ZoneId) = Instant.ofEpochMilli(t).atZone(zone)

/** Час, в который пользователь обычно выполняет задачи (медиана последних 30). */
fun usualHour(all: List<Task>, zone: ZoneId): Int {
  val hours = all.filter { it.done && it.doneAt > 0 }.sortedByDescending { it.doneAt }.take(30).map { local(it.doneAt, zone).hour }.sorted()
  return if (hours.size < 5) 10 else hours[hours.size / 2].coerceIn(8, 21)
}

fun tips(all: List<Task>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Tip> {
  val result = mutableListOf<Tip>()
  val today = local(now, zone).toLocalDate()
  val active = all.filter { !it.done }
  fun load(d: LocalDate) = active.count { local(it.dueAt, zone).toLocalDate() == d }
  fun free(from: LocalDate) = (1L..7L).map { from.plusDays(it) }.minByOrNull { load(it) }!!
  fun moved(t: Task, d: LocalDate, hour: LocalTime) = d.atTime(hour).atZone(zone).toInstant().toEpochMilli()

  // 1. Перегрузка: переносим самую неважную задачу на самый свободный день
  for (d in (0L..6L).map { today.plusDays(it) }) {
    val list = active.filter { local(it.dueAt, zone).toLocalDate() == d }
    if (list.size <= DAY_LIMIT) continue
    val t = list.filter { it.priority == 0 && it.lead == 0 && it.repeat == 0 && it.dueAt > now }.maxByOrNull { it.dueAt } ?: continue
    val to = free(d)
    result += Tip("load${t.id}", tr("На %s запланировано %s задач. Перенести «%s» на %s?", "${d.dayOfMonth}.${d.monthValue}", list.size, t.title, "${to.dayOfMonth}.${to.monthValue}"),
      tr("Перенести"), t, moveTo = moved(t, to, local(t.dueAt, zone).toLocalTime()))
  }
  // 2. Просроченное: предлагаем привычное время
  active.filter { it.dueAt < now && it.lead == 0 && it.repeat == 0 }.minByOrNull { it.dueAt }?.let { t ->
    val hour = usualHour(all, zone)
    val d = free(today)
    result += Tip("late${t.id}", tr("«%s» просрочено. Перенести на %s, %s:00?", t.title, "${d.dayOfMonth}.${d.monthValue}", hour), tr("Перенести"), t, moveTo = moved(t, d, LocalTime.of(hour, 0)))
  }
  // 3. Привычка: одна и та же задача с равными промежутками
  all.groupBy { it.title.trim().lowercase() }.values.forEach { same ->
    val t = same.firstOrNull { !it.done && it.repeat == 0 && it.lead == 0 && it.dueAt > now } ?: return@forEach
    val days = same.map { local(it.dueAt, zone).toLocalDate() }.distinct().sorted()
    if (days.size < 3) return@forEach
    val gap = days.zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b) }.sorted().let { it[it.size / 2] }
    val (repeat, name) = when (gap) { 1L -> 1 to "каждый день"; in 6L..8L -> 2 to "каждую неделю"; in 27L..32L -> 3 to "каждый месяц"; else -> return@forEach }
    result += Tip("habit${t.id}", tr("Вы часто планируете «%s». Повторять %s?", t.title, tr(name)), tr("Повторять"), t, repeat = repeat)
  }
  return result
}

/** Показывает одну подсказку за раз; ничего не меняет без нажатия. */
@Composable fun AssistantCard(all: List<Task>) {
  val c = LocalContext.current; val scope = rememberCoroutineScope()
  var hidden by remember { mutableStateOf(prefs(c).getStringSet("hidden", emptySet())!!.toSet()) }
  val tip = tips(all, System.currentTimeMillis()).firstOrNull { "${LocalDate.now()}:${it.key}" !in hidden } ?: return
  fun hide() {
    hidden = hidden.filter { it.startsWith("${LocalDate.now()}") }.toSet() + "${LocalDate.now()}:${tip.key}"
    prefs(c).edit().putStringSet("hidden", hidden).apply()
  }
  Column(Modifier.fillMaxWidth().glass(true).padding(16.dp)) {
    Text(tr("✦ Помощник"), color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
    Text(tip.text)
    Row {
      TextButton({
        hide()
        scope.launch {
          if (tip.repeat == 0) Reminders.snooze(c, tip.task.id, tip.moveTo)
          else Reminders.add(c, tip.task.copy(repeat = tip.repeat, anchor = tip.task.dueAt))
        }
      }) { Text(tip.action) }
      TextButton({ hide() }) { Text(tr("Не сейчас")) }
    }
  }
}
