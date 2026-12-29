package ua.smartreminder

import android.content.Context
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.net.URL
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class VoiceQuery(val from: LocalDate, val days: Int, val plans: Boolean, val weather: Boolean)
class Sky(val min: Int, val max: Int, val rain: Int, val code: Int)
class Weather(val now: Int, val precipitation: Double, val code: Int, val days: Map<LocalDate, Sky>)

private val counts = listOf("один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять", "десять")
private val planWords = "планы план дела задачи график расписание".split(" ")
private val weatherWords = "погода погоду прогноз дождь снег осадки температура градусов зонт".split(" ")
private val fillers = ("какие какая какой каков покажи назови скажи расскажи что у меня мои мой на в во и с по за а как " +
  "сейчас будет ли нужен сколько там улице все весь всю сегодня завтра послезавтра день дня дней неделя неделю неделе " +
  "ближайшие следующие следующей следующую эту этой").split(" ")

/** null, если фраза не запрос: хоть одно постороннее слово означает новую задачу. */
fun parseQuery(phrase: String, today: LocalDate): VoiceQuery? {
  val w = phrase.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim().split(Regex("\\s+"))
  var count: Int? = null
  w.forEachIndexed { i, s ->
    val n = s.toIntOrNull() ?: (counts.indexOf(s) + 1).takeIf { it > 0 }
    if (n != null && w.getOrNull(i + 1) in listOf("день", "дня", "дней")) count = n.coerceIn(1, 14)
    else if (s !in fillers && s !in planWords && s !in weatherWords) return null
  }
  val weather = w.any { it in weatherWords }
  val plans = w.any { it in planWords } || (!weather && "что" in w && w.any { it in listOf("сегодня", "завтра", "послезавтра", "неделе", "неделю") })
  if (!plans && !weather) return null
  val week = w.any { it.startsWith("недел") }
  val nextWeek = week && w.any { it.startsWith("следующ") }
  val (from, days) = when {
    count != null -> today to count!!
    nextWeek -> today.plusDays((8 - today.dayOfWeek.value).toLong()) to 7
    week -> today to 7
    "послезавтра" in w -> today.plusDays(2) to 1
    "сегодня" in w && "завтра" in w -> today to 2
    "завтра" in w -> today.plusDays(1) to 1
    else -> today to 1
  }
  return VoiceQuery(from, days, plans, weather)
}

private fun plural(n: Int, one: String, few: String, many: String) =
  if (n % 100 in 11..14) many else when (n % 10) { 1 -> one; 2, 3, 4 -> few; else -> many }

private fun skyName(code: Int) = when (code) {
  0 -> "ясно"; 1, 2 -> "переменная облачность"; 3 -> "пасмурно"; 45, 48 -> "туман"
  in 51..67, in 80..82 -> "дождь"; in 71..77, 85, 86 -> "снег"; in 95..99 -> "гроза"; else -> "без уточнений по небу"
}

private fun dayName(d: LocalDate, today: LocalDate) = when (d) {
  today -> "Сегодня"; today.plusDays(1) -> "Завтра"; today.plusDays(2) -> "Послезавтра"
  else -> d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("ru")))
}

private fun forecast(s: Sky) = "от ${s.min} до ${s.max} градусов, ${skyName(s.code)}, вероятность осадков ${s.rain}%"

/** Один устный ответ: дела по дням (важные раньше), рядом погода этого дня. */
fun answer(q: VoiceQuery, all: List<Task>, weather: Weather?, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
  fun at(t: Long) = Instant.ofEpochMilli(t).atZone(zone)
  val today = at(now).toLocalDate()
  val dates = (0 until q.days).map { q.from.plusDays(it.toLong()) }
  val out = mutableListOf<String>()
  if (q.weather || weather == null) {
    if (weather == null) out += "Погоду получить не удалось."
    else if (q.days == 1 && q.from == today) out += "Сейчас ${weather.now} ${plural(Math.abs(weather.now), "градус", "градуса", "градусов")}, ${skyName(weather.code)}, " +
      (if (weather.precipitation > 0) "идут осадки." else "осадков нет.")
  }
  if (!q.plans) {
    if (weather != null && !(q.days == 1 && q.from == today)) dates.forEach { d ->
      out += "${dayName(d, today)}: " + (weather.days[d]?.let { forecast(it) } ?: "прогноза нет") + "."
    }
    return out.joinToString(" ")
  }
  // Повторяющаяся задача хранится один раз: разворачиваем повторы до конца периода.
  val items = all.filter { !it.done }.flatMap { t ->
    generateSequence(t.dueAt) { if (t.repeat == 0) null else nextOccurrence(t.anchor, it, t.repeat, zone) }
      .takeWhile { !at(it).toLocalDate().isAfter(dates.last()) }.map { t to it }.toList()
  }.filter { at(it.second).toLocalDate() in dates }
  val total = items.size
  if (total == 0) out += "Дел на этот период нет."
  else if (q.days > 1) out += "Всего $total ${plural(total, "дело", "дела", "дел")}."
  dates.forEach { d ->
    val list = items.filter { at(it.second).toLocalDate() == d }
      .sortedWith(compareByDescending<Pair<Task, Long>> { it.first.priority }.thenBy { it.second })
    if (list.isEmpty() && q.days > 1) return@forEach
    val sky = weather?.days?.get(d)?.let { " Погода: ${forecast(it)}." } ?: ""
    out += "${dayName(d, today)}: ${list.size} ${plural(list.size, "дело", "дела", "дел")}." +
      list.joinToString("") { " ${at(it.second).format(DateTimeFormatter.ofPattern("H:mm"))}, ${it.first.title}." } + sky
  }
  return out.joinToString(" ")
}

/** Свежая погода для выбранного в приложении города; null без сети. */
suspend fun loadWeather(c: Context): Weather? = withContext(Dispatchers.IO) {
  try {
    val lat = prefs(c).getString("lat", "46.48")!!; val lon = prefs(c).getString("lon", "30.73")!!
    val con = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,precipitation,weather_code" +
      "&daily=temperature_2m_min,temperature_2m_max,precipitation_probability_max,weather_code&timezone=auto&forecast_days=16")
      .openConnection().apply { connectTimeout = 8000; readTimeout = 8000 }
    val j = JSONObject(con.getInputStream().bufferedReader().use { it.readText() })
    val now = j.getJSONObject("current"); val d = j.getJSONObject("daily")
    val days = (0 until d.getJSONArray("time").length()).associate {
      LocalDate.parse(d.getJSONArray("time").getString(it)) to Sky(d.getJSONArray("temperature_2m_min").getDouble(it).roundToInt(),
        d.getJSONArray("temperature_2m_max").getDouble(it).roundToInt(), d.getJSONArray("precipitation_probability_max").optInt(it),
        d.getJSONArray("weather_code").optInt(it))
    }
    Weather(now.getDouble("temperature_2m").roundToInt(), now.getDouble("precipitation"), now.getInt("weather_code"), days)
  } catch (e: kotlinx.coroutines.CancellationException) { throw e
  } catch (e: Exception) { null }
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
    if (ok && tts.setLanguage(Locale("ru", "RU")) >= TextToSpeech.LANG_AVAILABLE) {
      tts.stop()
      // движок ограничивает длину одной реплики, поэтому читаем по предложениям
      text.split(Regex("(?<=\\.) ")).forEachIndexed { i, s -> tts.speak(s, TextToSpeech.QUEUE_ADD, null, "answer$i") }
    }
    else Toast.makeText(c, "Нет русского голоса: проверьте синтез речи в настройках телефона", Toast.LENGTH_LONG).show()
    pending = null
  }
  return { pending = it }
}
