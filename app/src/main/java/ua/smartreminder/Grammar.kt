package ua.smartreminder

import java.time.*

/** Правила разбора фразы для одного языка. Всё работает на телефоне, без облака. */
class Grammar(
  val speech: String,
  numbers: Map<String, Int>, numberAfter: String,
  val prepare: (String) -> String,
  val relative: String, val half: String,
  val days: List<String>,
  val weekdays: List<String>, val weekdayPrefix: String,
  val months: List<String>, val dates: List<Pair<String, Boolean>>, // шаблон и «месяц стоит первым»
  val times: List<String>, val pm: List<String>, val am: List<String>,
  val unclear: Regex,
  val categories: List<List<String>>,
  val urgent: String, val important: String,
  val prefixes: List<String>,
  val nextWeekday: String, val weekend: String, val weekendDays: List<String>,
  val separators: String, // чем в речи соединяют две задачи
) {
  private val word = numbers.keys.sortedByDescending { it.length }.joinToString("|") // «тридцать» раньше «три»
  private val tens = numbers.filterValues { it >= 20 && it % 10 == 0 }.keys.joinToString("|")
  private val number = "(?:(?:$tens) (?:$word)|$word)"
  private val spoken = Regex("(?<= ($numberAfter) )$number(?: $number)?(?= )(?! раз)")
  private val one = Regex(number)
  private val values = numbers

  /** «в семь тридцать» -> «в 7 30», «через два часа» -> «через 2 часа». */
  fun digits(text: String): String = prepare(text).replace(spoken) { m ->
    one.findAll(m.value).joinToString(" ") { n -> "%02d".format(n.value.split(" ").sumOf { values.getValue(it) }) }
  }
}

private fun alt(list: List<String>) = list.joinToString("|")
private val dotted = "\\d{1,2}[./]\\d{1,2}([./]\\d{2,4})?|20\\d\\d"

private val ru: Grammar = run {
  val months = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
  val weekdays = listOf("понедельник", "вторник", "сред[уа]", "четверг", "пятниц[уа]", "суббот[уа]", "воскресенье")
  val forms = "понедельник\\S*|вторник\\S*|сред(а|у|ы|е|ой|ам)|четверг\\S*|пятниц\\S*|суббот\\S*|воскресень\\S*"
  Grammar("ru-RU",
    mapOf("один" to 1, "одну" to 1, "два" to 2, "две" to 2, "три" to 3, "четыре" to 4, "пять" to 5, "шесть" to 6,
      "семь" to 7, "восемь" to 8, "девять" to 9, "десять" to 10, "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13,
      "четырнадцать" to 14, "пятнадцать" to 15, "шестнадцать" to 16, "семнадцать" to 17, "восемнадцать" to 18, "девятнадцать" to 19,
      "двадцать" to 20, "тридцать" to 30, "сорок" to 40, "пятьдесят" to 50), "в|через",
    { it.replace(Regex(" в час(?= (дня|ночи) )"), " в 1") },
    " через (\\d+ |полтора |)(минут[уы]?|час(а|ов)?)(?= )", "полтора",
    listOf("сегодня", "завтра", "послезавтра"),
    weekdays, "(в|во) ",
    months, listOf(" (\\d{1,2}) (${alt(months)})(?= )" to false),
    listOf(" в (\\d{1,2})(?:[:. ](\\d{2}))?(?: час(?:а|ов)?)?(?: (утра|дня|вечера|ночи))?(?= )"), listOf("дня", "вечера"), listOf("утра", "ночи"),
    Regex(" ($forms|${alt(months)}|числа|через|следующ\\S*|выходн\\S*|$dotted)(?= )"),
    listOf(listOf("позвон", "звонок", "набрать"), listOf("купи", "магазин"), listOf("встреч", "собрани"),
      listOf("оплат", "заплат", "счет", "счёт"), listOf("дом", "убра", "постира", "полить")),
    "срочн\\S*", "важн\\S*", listOf("напомни мне ", "напомни "),
    " (в|во) следующ(?:ий|ую|ее) (${alt(weekdays)})(?= )", " на выходных(?= )", listOf("в субботу", "в воскресенье"),
    "а также|а потом|потом|затем|и")
}

private val uk: Grammar = run {
  val months = listOf("січня", "лютого", "березня", "квітня", "травня", "червня", "липня", "серпня", "вересня", "жовтня", "листопада", "грудня")
  val weekdays = listOf("понеділок", "вівторок", "середу", "четвер", "п'ятницю", "суботу", "неділю")
  val forms = "понеділ\\S*|вівтор\\S*|серед(а|у|и|і|ою|ам|ах)|що(понеділ|вівтор|серед|четвер|п'ятниц|субот|неділ|дня|тижня|місяця)\\S*|четвер(га|гу|гам)?|п'ятниц\\S*|субот\\S*|неділ\\S*"
  // «о п'ятій», «о двадцять першій»
  val ordinals = listOf("першій", "другій", "третій", "четвертій", "п'ятій", "шостій", "сьомій", "восьмій", "дев'ятій", "десятій",
    "одинадцятій", "дванадцятій", "тринадцятій", "чотирнадцятій", "п'ятнадцятій", "шістнадцятій", "сімнадцятій", "вісімнадцятій",
    "дев'ятнадцятій", "двадцятій", "двадцять першій", "двадцять другій", "двадцять третій")
  val cardinals = listOf("один", "два", "три", "чотири", "п'ять", "шість", "сім", "вісім", "дев'ять", "десять",
    "одинадцять", "дванадцять", "тринадцять", "чотирнадцять", "п'ятнадцять", "шістнадцять", "сімнадцять", "вісімнадцять",
    "дев'ятнадцять", "двадцять", "двадцять один", "двадцять два", "двадцять три")
  val ordinal = Regex("(?<= (о|об) )(${ordinals.sortedByDescending { it.length }.joinToString("|")})(?= )")
  Grammar("uk-UA",
    mapOf("один" to 1, "одну" to 1, "одна" to 1, "два" to 2, "дві" to 2, "три" to 3, "чотири" to 4, "п'ять" to 5, "шість" to 6,
      "сім" to 7, "вісім" to 8, "дев'ять" to 9, "десять" to 10, "одинадцять" to 11, "дванадцять" to 12, "тринадцять" to 13,
      "чотирнадцять" to 14, "п'ятнадцять" to 15, "шістнадцять" to 16, "сімнадцять" to 17, "вісімнадцять" to 18, "дев'ятнадцять" to 19,
      "двадцять" to 20, "тридцять" to 30, "сорок" to 40, "п'ятдесят" to 50), "о|об|в|у|через",
    { s -> s.replace('’', '\'').replace('ʼ', '\'').replace(ordinal) { cardinals[ordinals.indexOf(it.value)] } },
    " через (\\d+ |півтори |)(хвилин[уи]?|годин[уи]?)(?= )", "півтори",
    listOf("сьогодні", "завтра", "післязавтра"),
    weekdays, "(в|у) ",
    months, listOf(" (\\d{1,2}) (${alt(months)})(?= )" to false),
    listOf(" (?:о|об|в|у) (\\d{1,2})(?:[:. ](\\d{2}))?(?: годині| година| годин)?(?: (ранку|дня|вечора|ночі))?(?= )"),
    listOf("дня", "вечора"), listOf("ранку", "ночі"),
    Regex("^ (що|які|яка|коли) | ($forms|${alt(months)}|числа|через|наступн\\S*|вихідн\\S*|пів|$dotted)(?= )"),
    listOf(listOf("подзвон", "зателефон", "дзвін", "набрати"), listOf("купи", "магазин"), listOf("зустр", "збор", "нарад"),
      listOf("оплат", "сплат", "заплат", "рахун"), listOf("дім", "вдома", "прибра", "випрати", "полити")),
    "термінов\\S*", "важлив\\S*", listOf("нагадай мені ", "нагадай "),
    " (в|у) наступн(?:ий|у) (${alt(weekdays)})(?= )", " на вихідних(?= )", listOf("в суботу", "в неділю"),
    "а також|а потім|потім|потом|та|й|і")
}

private val en: Grammar = run {
  val months = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
  val weekdays = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
  val part = "(?: ?(am|pm))?(?: o'clock)?(?: (in the morning|in the afternoon|in the evening|at night))?"
  Grammar("en-US",
    mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
      "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
      "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50), "at|in",
    { it.replace('’', '\'').replace(Regex("\\ba\\.m\\.?"), "am").replace(Regex("\\bp\\.m\\.?"), "pm")
      .replace(" in half an hour ", " in 30 minutes ").replace(Regex(" in an? (?=(hour|minute) )"), " in 1 ") },
    " in (\\d+ |)(minutes?|hours?)(?= )", "",
    listOf("today", "tomorrow", "the day after tomorrow"),
    weekdays, "(?:on |this )?",
    months, listOf(" (?:on )?(?:the )?(\\d{1,2})(?:st|nd|rd|th)?(?: of)? (${alt(months)})(?= )" to false,
      " (?:on )?(${alt(months)}) (\\d{1,2})(?:st|nd|rd|th)?(?= )" to true),
    listOf(" at (\\d{1,2})(?:[:. ](\\d{2}))?$part(?= )", " (\\d{1,2})(?::(\\d{2}))? ?(am|pm)(?= )"),
    listOf("pm", "in the afternoon", "in the evening"), listOf("am", "in the morning", "at night"),
    Regex("^ (what|which|when) | (${alt(weekdays.map { "$it\\S*" })}|january|february|april|june|july|august|september|october|november|december" +
      "|next|every|weekend\\S*|tonight|half past|quarter|in \\d+ (days?|weeks?|months?)|$dotted)(?= )"),
    listOf(listOf("call", "phone"), listOf("buy", "shop", "store"), listOf("meet", "appointment"),
      listOf("pay", "bill", "invoice"), listOf("clean", "laundry", "water the", "home")),
    "urgent(?:ly)?", "important", listOf("remind me to ", "remind me "),
    " (?:on )?next (${alt(weekdays)})(?= )", " (?:on the|at the|this|on) weekend(?= )", listOf("on saturday", "on sunday"),
    "and then|and also|and|then|also")
}

fun grammar(lang: String) = when (lang) { "uk" -> uk; "en" -> en; else -> ru }

/**
 * Два варианта даты, когда фразу можно понять по-разному («в следующую пятницу», «на выходных»).
 * Пустой список значит, что спрашивать не о чем.
 */
fun voiceChoices(phrase: String, now: ZonedDateTime = ZonedDateTime.now(), lang: String = "ru"): List<Task> {
  val g = grammar(lang)
  val text = g.digits(" ${phrase.lowercase().trimEnd('.', '!', '?')} ")
  val next = Regex(g.nextWeekday).find(text)
  val options = if (next != null) {
    val plain = if (lang == "en") " on ${next.groupValues[1]}" else " ${next.groupValues[1]} ${next.groupValues[2]}"
    val first = parseVoice(text.replaceRange(next.range, plain).trim(), now, lang)
    val later = Instant.ofEpochMilli(first.dueAt).atZone(now.zone).plusWeeks(1).toInstant().toEpochMilli()
    listOf(first, first.copy(dueAt = later, nextAlarm = if (first.nextAlarm == 0L) 0 else later))
  } else {
    val weekend = Regex(g.weekend).find(text) ?: return emptyList()
    g.weekendDays.map { parseVoice(text.replaceRange(weekend.range, " $it").trim(), now, lang) }.sortedBy { it.dueAt }
  }
  return if (options.all { it.nextAlarm > 0 }) options else emptyList()
}

/** Одна задача из фразы и момент, от которого считать её дату. */
data class Part(val text: String, val now: ZonedDateTime, val unsureDay: Boolean = false)

/**
 * Делит фразу на задачи: «завтра в 10 позвонить маме и в 15 встреча». Часть считается отдельной задачей,
 * только если в ней есть и название, и своя дата или время, поэтому «хлеб и молоко» не делится.
 * Задача без дня получает день предыдущей.
 */
fun splitTasks(phrase: String, now: ZonedDateTime = ZonedDateTime.now(), lang: String = "ru"): List<Part> {
  val g = grammar(lang)
  val whole = listOf(Part(phrase, now))
  val text = " ${phrase.lowercase().trimEnd('.', '!', '?')} "
  fun has(patterns: List<String>, s: String) = patterns.any { Regex(it).containsMatchIn(s) }
  fun hasDay(s: String) = g.unclear.containsMatchIn(s) || has(g.days.map { " $it(?= )" } +
    g.weekdays.map { " ${g.weekdayPrefix}$it(?= )" } + g.dates.map { it.first } + g.nextWeekday + g.weekend, s)
  fun hasTime(s: String) = has(g.times + g.relative, s)
  fun complete(s: String): Boolean {
    val d = g.digits(" ${s.trim()} ")
    return (hasDay(d) || hasTime(d)) && parseVoice(s.trim(), now, lang).title.isNotBlank()
  }
  val cuts = Regex("(?:[;,]|\\.(?= ))(?: (?:${g.separators})(?= ))?| (?:${g.separators})(?= )").findAll(text).toList()
  val parts = mutableListOf<IntRange>()
  var start = 0
  for (end in cuts.map { it.range.first to it.range.last + 1 } + (text.length to text.length)) {
    if (complete(text.substring(start, end.first))) { parts.add(start until end.first); start = end.second }
  }
  if (parts.size < 2) return whole
  if (start < text.length) parts[parts.lastIndex] = parts.last().first until text.length // хвост без даты

  val result = mutableListOf<Part>()
  var day: ZonedDateTime? = null // начало дня предыдущей задачи
  var unsure = false
  for (range in parts) {
    val s = text.substring(range.first, range.last + 1).trim()
    val d = g.digits(" $s ")
    val own = hasDay(d) || Regex(g.relative).containsMatchIn(d)
    val part = if (own) Part(s, now) else Part(s, day ?: now, unsure)
    result.add(part)
    if (own) {
      val task = parseVoice(s, now, lang)
      unsure = task.nextAlarm == 0L || voiceChoices(s, now, lang).isNotEmpty()
      day = if (unsure) null else Instant.ofEpochMilli(task.dueAt).atZone(now.zone).toLocalDate().atStartOfDay(now.zone).takeIf { it.isAfter(now) }
    }
  }
  return result
}
