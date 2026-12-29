package ua.smartreminder

import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val todayQuery = Regex("(?:(?:какие|покажи|назови|скажи|расскажи|что) )?(?:(?:у меня|мои|мой) )?(?:(?:планы|дела|задачи|график|расписание)(?: (?:на )?сегодня)?|(?:на )?сегодня)")

/** Вся фраза должна быть запросом: «сдать график в пять» остаётся новой задачей. */
fun isTodayQuery(phrase: String) =
  todayQuery.matches(phrase.lowercase().replace(Regex("[^\\p{L} ]"), "").replace(Regex("\\s+"), " ").trim())

/** Все невыполненные дела на сегодня: сначала по приоритету, затем по времени. */
fun todaySummary(all: List<Task>, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
  fun at(t: Long) = Instant.ofEpochMilli(t).atZone(zone)
  val list = all.filter { !it.done && at(it.dueAt).toLocalDate() == at(now).toLocalDate() }
    .sortedWith(compareByDescending<Task> { it.priority }.thenBy { it.dueAt })
  if (list.isEmpty()) return "На сегодня дел нет."
  val n = list.size
  val noun = if (n % 100 in 11..14) "дел" else when (n % 10) { 1 -> "дело"; 2, 3, 4 -> "дела"; else -> "дел" }
  return "На сегодня $n $noun. " + list.joinToString(" ") { "${at(it.dueAt).format(DateTimeFormatter.ofPattern("H:mm"))}, ${it.title}." }
}

/** Озвучивает ответ; текст на экран не выводится. */
@Composable fun rememberSpeaker(): (String) -> Unit {
  val c = LocalContext.current
  var ready by remember { mutableStateOf<Boolean?>(null) }
  var pending by remember { mutableStateOf<String?>(null) }
  val tts = remember { TextToSpeech(c.applicationContext) { ready = it == TextToSpeech.SUCCESS } }
  DisposableEffect(tts) { onDispose { tts.shutdown() } }
  LaunchedEffect(ready, pending) {
    val text = pending ?: return@LaunchedEffect
    val ok = ready ?: return@LaunchedEffect // движок ещё запускается
    if (ok && tts.setLanguage(Locale("ru", "RU")) >= TextToSpeech.LANG_AVAILABLE) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "today")
    else Toast.makeText(c, "Нет русского голоса: проверьте синтез речи в настройках телефона", Toast.LENGTH_LONG).show()
    pending = null
  }
  return { pending = it }
}
