package ua.smartreminder

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.net.URL
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

class VoiceQuery(val from: LocalDate, val days: Int, val plans: Boolean, val weather: Boolean)
class Sky(val min: Int, val max: Int, val rain: Int, val code: Int)
class Weather(val now: Int, val precipitation: Double, val code: Int, val days: Map<LocalDate, Sky>)

/** Слова, по которым вопрос отличается от новой задачи, и фразы ответа на одном языке. */
private class Ask(
  numbers: String, val dayUnits: String, plans: String, weather: String, val strong: Regex, val starters: List<String>,
  fillers: String, val today: String, val tomorrow: String, val afterTomorrow: String, val week: Regex, val next: Regex,
  val weekend: Regex, val locale: Locale,
) {
  val counts = numbers.split(" ")
  val planWords = plans.split(" ")
  val weatherWords = weather.split(" ")
  val fillerWords = fillers.split(" ")
}

private val askRu = Ask("один два три четыре пять шесть семь восемь девять десять", "день дня дней",
  "планы план дела задачи график расписание", "погода погоду погоде погодой прогноз дождь дождя снег осадки температура градусов зонт",
  Regex("(погод|прогноз|дожд|снег|осадк|температур|градус).*"),
  "какая какой какие какова каков что будет покажи назови скажи расскажи сколько нужен нужна ожидается как".split(" "),
  "какие какая какой каков какова покажи назови скажи расскажи что у меня мои мой мне на в во и с по за а как ну " +
    "сейчас будет ли нужен нужна сколько там улице все весь всю сегодня завтра послезавтра день дня дней неделя неделю неделе " +
    "ближайшие следующие следующей следующую эту этой эти выходные выходных пожалуйста ожидается",
  "сегодня", "завтра", "послезавтра", Regex("недел.*"), Regex("следующ.*"), Regex("выходн.*"), Locale("ru", "RU"))

private val askUk = Ask("один два три чотири п'ять шість сім вісім дев'ять десять", "день дні днів",
  "плани план справи завдання графік розклад", "погода погоду погоді погодою прогноз дощ дощу сніг опади температура градусів парасоля парасолю",
  Regex("(погод|прогноз|дощ|сніг|опад|температур|градус).*"),
  "яка який які що чи буде покажи назви скажи розкажи скільки потрібна очікується як".split(" "),
  "яка який які покажи назви скажи розкажи що в у мене мої мій мені на і й та з по за а як ну " +
    "зараз буде чи потрібна скільки там вулиці всі весь всю сьогодні завтра післязавтра день дні днів тиждень тижні тижня " +
    "найближчі наступні наступному наступного наступний цьому цей ці вихідні вихідних будь ласка очікується надворі",
  "сьогодні", "завтра", "післязавтра", Regex("тиж[дн].*"), Regex("наступн.*"), Regex("вихідн.*"), Locale("uk", "UA"))

private val askEn = Ask("one two three four five six seven eight nine ten", "day days",
  "plans plan tasks schedule agenda", "weather forecast rain snow temperature degrees umbrella raining snowing rainy",
  Regex("(weather|forecast|rain|snow|temperature|degrees).*"),
  "what what's how how's will is do does show tell".split(" "),
  "what what's how how's will is it do does i have my me show tell the a an for on in at of to and going be there " +
    "outside now today tomorrow day days after week weekend next this coming please like need any are",
  "today", "tomorrow", "after", Regex("week"), Regex("next"), Regex("weekend"), Locale("en", "US"))

private fun ask(lang: String) = when (lang) { "uk" -> askUk; "en" -> askEn; else -> askRu }

/** null, если фраза не вопрос о планах или погоде: тогда это новая задача. */
fun parseQuery(phrase: String, today: LocalDate, lang: String = "ru"): VoiceQuery? {
  val a = ask(lang); val g = grammar(lang)
  val text = phrase.lowercase().replace('’', '\'').replace('ʼ', '\'').replace(Regex("[^\\p{L}\\p{N}' ]"), " ").trim()
  val w = text.split(Regex("\\s+"))
  val weekdayPatterns = g.weekdays.map { Regex(" ${g.weekdayPrefix}$it(?= )") }
  val weekday = weekdayPatterns.indexOfFirst { it.containsMatchIn(" $text ") }
  var rest = " $text "
  weekdayPatterns.forEach { rest = it.replace(rest, " ") }
  var count: Int? = null
  var extra = false // есть слова, не относящиеся к вопросу
  val left = rest.trim().split(Regex("\\s+"))
  left.forEachIndexed { i, s ->
    val n = s.toIntOrNull() ?: (a.counts.indexOf(s) + 1).takeIf { it > 0 }
    if (n != null && left.getOrNull(i + 1) in a.dayUnits.split(" ")) count = n.coerceIn(1, 14)
    else if (s !in a.fillerWords && s !in a.planWords && s !in a.weatherWords) extra = true
  }
  // «какая погода в Одессе» остаётся вопросом, «купить зонт завтра» задачей
  val asked = w.firstOrNull { it !in listOf("а", "и", "ну", "і", "and", "so") } in a.starters && w.any { a.strong.matches(it) }
  if (extra && (!asked || g.times.any { Regex(it).containsMatchIn(g.digits(" $text ")) })) return null
  val weather = w.any { it in a.weatherWords || a.strong.matches(it) }
  val week = w.any { a.week.matches(it) }
  val weekend = w.any { a.weekend.matches(it) }
  val dated = week || weekend || weekday >= 0 || w.any { it in listOf(a.today, a.tomorrow) }
  val plans = w.any { it in a.planWords } || (!weather && w.any { it in listOf("что", "що", "what", "what's") } && dated)
  if (!plans && !weather) return null
  val saturday = today.plusDays(((6 - today.dayOfWeek.value + 7) % 7).toLong())
  val (from, days) = when {
    count != null -> today to count!!
    weekend -> if (today.dayOfWeek == DayOfWeek.SUNDAY) today to 1 else saturday to 2
    week && w.any { a.next.matches(it) } -> today.plusDays((8 - today.dayOfWeek.value).toLong()) to 7
    week -> today to 7
    weekday >= 0 -> today.plusDays(((weekday + 1 - today.dayOfWeek.value + 7) % 7).toLong()) to 1
    a.afterTomorrow in w -> today.plusDays(2) to 1
    a.today in w && a.tomorrow in w -> today to 2
    a.tomorrow in w -> today.plusDays(1) to 1
    else -> today to 1
  }
  return VoiceQuery(from, days, plans, weather)
}

private fun plural(lang: String, n: Int, forms: List<String>): String {
  if (lang == "en") return forms[if (n == 1) 0 else 1]
  return if (n % 100 in 11..14) forms[2] else when (n % 10) { 1 -> forms[0]; 2, 3, 4 -> forms[1]; else -> forms[2] }
}

private fun pick(lang: String, ru: String, uk: String, en: String) = when (lang) { "uk" -> uk; "en" -> en; else -> ru }

private fun skyName(lang: String, code: Int) = when (code) {
  0 -> pick(lang, "ясно", "ясно", "clear")
  1, 2 -> pick(lang, "переменная облачность", "мінлива хмарність", "partly cloudy")
  3 -> pick(lang, "пасмурно", "хмарно", "overcast")
  45, 48 -> pick(lang, "туман", "туман", "fog")
  in 51..67, in 80..82 -> pick(lang, "дождь", "дощ", "rain")
  in 71..77, 85, 86 -> pick(lang, "снег", "сніг", "snow")
  in 95..99 -> pick(lang, "гроза", "гроза", "thunderstorm")
  else -> pick(lang, "без уточнений по небу", "без уточнень щодо неба", "sky unknown")
}

private fun dayName(lang: String, d: LocalDate, today: LocalDate) = when (d) {
  today -> pick(lang, "Сегодня", "Сьогодні", "Today")
  today.plusDays(1) -> pick(lang, "Завтра", "Завтра", "Tomorrow")
  today.plusDays(2) -> pick(lang, "Послезавтра", "Післязавтра", "The day after tomorrow")
  else -> d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", ask(lang).locale))
}

private fun forecast(lang: String, s: Sky) = pick(lang,
  "от ${s.min} до ${s.max} градусов, ${skyName(lang, s.code)}, вероятность осадков ${s.rain}%",
  "від ${s.min} до ${s.max} градусів, ${skyName(lang, s.code)}, ймовірність опадів ${s.rain}%",
  "from ${s.min} to ${s.max} degrees, ${skyName(lang, s.code)}, ${s.rain}% chance of precipitation")

/** Один устный ответ: дела по дням (важные раньше), рядом погода этого дня. */
fun answer(q: VoiceQuery, all: List<Task>, weather: Weather?, now: Long, zone: ZoneId = ZoneId.systemDefault(), lang: String = "ru"): String {
  fun at(t: Long) = Instant.ofEpochMilli(t).atZone(zone)
  val today = at(now).toLocalDate()
  val dates = (0 until q.days).map { q.from.plusDays(it.toLong()) }
  val out = mutableListOf<String>()
  fun tasks(n: Int) = "$n " + plural(lang, n, pick(lang, "дело дела дел", "справа справи справ", "task tasks tasks").split(" "))
  if (q.weather || weather == null) {
    if (weather == null) out += pick(lang, "Погоду получить не удалось.", "Погоду отримати не вдалося.", "Could not get the weather.")
    else if (q.days == 1 && q.from == today) {
      val degrees = plural(lang, Math.abs(weather.now), pick(lang, "градус градуса градусов", "градус градуси градусів", "degree degrees degrees").split(" "))
      val wet = weather.precipitation > 0
      out += pick(lang, "Сейчас", "Зараз", "Now") + " ${weather.now} $degrees, ${skyName(lang, weather.code)}, " +
        if (wet) pick(lang, "идут осадки.", "ідуть опади.", "with precipitation.") else pick(lang, "осадков нет.", "опадів немає.", "no precipitation.")
    }
  }
  if (!q.plans) {
    if (weather != null && !(q.days == 1 && q.from == today)) dates.forEach { d ->
      out += "${dayName(lang, d, today)}: " + (weather.days[d]?.let { forecast(lang, it) } ?: pick(lang, "прогноза нет", "прогнозу немає", "no forecast")) + "."
    }
    return out.joinToString(" ")
  }
  // Повторяющаяся задача хранится один раз: разворачиваем повторы до конца периода.
  val items = all.filter { !it.done }.flatMap { t ->
    generateSequence(t.dueAt) { if (t.repeat == 0) null else nextOccurrence(t.anchor, it, t.repeat, zone) }
      .takeWhile { !at(it).toLocalDate().isAfter(dates.last()) }.map { t to it }.toList()
  }.filter { at(it.second).toLocalDate() in dates }
  val total = items.size
  if (total == 0) out += pick(lang, "Дел на этот период нет.", "Справ на цей період немає.", "No tasks for this period.")
  else if (q.days > 1) out += pick(lang, "Всего", "Усього", "In total") + " ${tasks(total)}."
  dates.forEach { d ->
    val list = items.filter { at(it.second).toLocalDate() == d }
      .sortedWith(compareByDescending<Pair<Task, Long>> { it.first.priority }.thenBy { it.second })
    if (list.isEmpty() && q.days > 1) return@forEach
    val sky = weather?.days?.get(d)?.let { " " + pick(lang, "Погода", "Погода", "Weather") + ": ${forecast(lang, it)}." } ?: ""
    out += "${dayName(lang, d, today)}: ${tasks(list.size)}." +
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
    parseWeather(JSONObject(con.getInputStream().bufferedReader().use { it.readText() }))
  } catch (e: kotlinx.coroutines.CancellationException) { throw e
  } catch (e: Exception) { Log.w("SmartReminder", "Погода не загружена", e); null }
}

/** День без значений пропускается и не лишает ответа остальные дни и текущую погоду. */
fun parseWeather(j: JSONObject): Weather {
  val now = j.getJSONObject("current"); val d = j.getJSONObject("daily")
  val time = d.getJSONArray("time")
  val min = d.getJSONArray("temperature_2m_min"); val max = d.getJSONArray("temperature_2m_max")
  val days = (0 until time.length()).filter { !min.isNull(it) && !max.isNull(it) }.associate {
    LocalDate.parse(time.getString(it)) to Sky(min.getDouble(it).roundToInt(), max.getDouble(it).roundToInt(),
      d.getJSONArray("precipitation_probability_max").optInt(it), d.getJSONArray("weather_code").optInt(it))
  }
  return Weather(now.getDouble("temperature_2m").roundToInt(), now.optDouble("precipitation", 0.0), now.optInt("weather_code", -1), days)
}

/** Озвучивает ответ. Если озвучить не получилось, показывает его текстом, чтобы ответ не пропал. */
@Composable fun rememberSpeaker(): (String) -> Unit {
  val c = LocalContext.current
  var ready by remember { mutableStateOf<Boolean?>(null) }
  var pending by remember { mutableStateOf<String?>(null) }
  var unread by remember { mutableStateOf<Pair<String, String>?>(null) } // причина и текст ответа
  val tts = remember { TextToSpeech(c.applicationContext) { ready = it == TextToSpeech.SUCCESS } }
  DisposableEffect(tts) { onDispose { tts.shutdown() } }
  LaunchedEffect(ready, pending) {
    val text = pending ?: return@LaunchedEffect
    if (ready == null) delay(5000) // движок ещё запускается; если ответит раньше, эффект начнётся заново
    val problem = when {
      ready != true -> "Синтез речи не запустился: проверьте его в настройках телефона"
      tts.setLanguage(Locale.forLanguageTag(grammar(appLang()).speech)) < TextToSpeech.LANG_AVAILABLE ->
        "Нет голоса для этого языка: проверьте синтез речи в настройках телефона"
      else -> {
        tts.stop()
        // движок ограничивает длину одной реплики, поэтому читаем по предложениям
        val results = text.split(Regex("(?<=\\.) ")).mapIndexed { i, s -> tts.speak(s, TextToSpeech.QUEUE_ADD, null, "answer$i") }
        if (TextToSpeech.ERROR in results) "Не удалось озвучить ответ: проверьте синтез речи в настройках телефона" else null
      }
    }
    if (problem != null) { Log.w("SmartReminder", problem); unread = problem to text }
    pending = null
  }
  unread?.let { (problem, text) ->
    AlertDialog({ unread = null },
      title = { Text(tr(problem), fontSize = 16.sp) },
      text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
      confirmButton = { TextButton({ unread = null }) { Text(tr("Закрыть")) } })
  }
  return { pending = it }
}
