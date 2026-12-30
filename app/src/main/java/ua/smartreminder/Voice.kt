package ua.smartreminder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*

const val MIC = "M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3M6 11a6 6 0 0 0 12 0M12 17v4"

/** Локальный разбор фразы на русском, украинском или английском: название, дата, время, категория, приоритет. */
fun parseVoice(phrase: String, now: ZonedDateTime = ZonedDateTime.now(), lang: String = "ru"): Task {
  val g = grammar(lang)
  var rest = g.digits(" ${phrase.lowercase().trimEnd('.', '!', '?')} ")
  fun take(pattern: String): MatchResult? = Regex(pattern).find(rest)?.also { rest = rest.replaceRange(it.range, " ") }
  var due: ZonedDateTime? = null
  take(g.relative)?.let {
    val n = it.groupValues[1].trim()
    val unit = it.groupValues[2]
    val hours = listOf("час", "годин", "hour").any { u -> unit.startsWith(u) }
    val minutes = if (n == g.half && n.isNotEmpty()) 90L else (n.toLongOrNull() ?: 1L) * if (hours) 60 else 1
    due = now.plusMinutes(minutes)
  }
  // длинные слова проверяются первыми: «the day after tomorrow» раньше «tomorrow»
  val days = listOf(2, 1, 0).firstOrNull { take(" ${g.days[it]}(?= )") != null }?.toLong()
  val weekday = g.weekdays.indices.firstOrNull { take(" ${g.weekdayPrefix}${g.weekdays[it]}(?= )") != null }
  var date: Pair<Int, Int>? = null // день и месяц
  for ((pattern, monthFirst) in g.dates) {
    val m = take(pattern) ?: continue
    val (a, b) = m.destructured
    date = if (monthFirst) b.toInt() to g.months.indexOf(a) + 1 else a.toInt() to g.months.indexOf(b) + 1
    break
  }
  var time: MatchResult? = null
  for (pattern in g.times) { time = take(pattern); if (time != null) break }
  var unclear = listOf(days, weekday, date).count { it != null } > 1
  if (due == null && (time != null || days != null || weekday != null || date != null)) {
    var h = time?.groupValues?.get(1)?.toInt() ?: 9
    val m = time?.groupValues?.get(2)?.toIntOrNull() ?: 0
    val part = time?.groupValues?.drop(3)?.firstOrNull { it.isNotEmpty() }
    if (part in g.pm && h < 12) h += 12
    else if (part in g.am && h == 12) h = 0
    else if (part == null && time != null && h in 1..7) h += 12 // «в пять» = 17:00
    var d = now.plusDays(days ?: 0).withHour(h.coerceAtMost(23)).withMinute(m.coerceAtMost(59)).withSecond(0).withNano(0)
    if (date != null) {
      val (day, month) = date
      // прошедшая дата относится к следующему году; несуществующую (31 апреля) не угадываем
      val found = (now.year..now.year + 1).filter { YearMonth.of(it, month).isValidDay(day) }
        .map { d.withDayOfMonth(1).withYear(it).withMonth(month).withDayOfMonth(day) }.firstOrNull { it.isAfter(now) }
      if (found == null) unclear = true else d = found
    } else if (weekday != null) {
      d = d.plusDays(((weekday + 1 - d.dayOfWeek.value + 7) % 7).toLong())
      if (!d.isAfter(now)) d = d.plusWeeks(1)
    } else if (days == null && !d.isAfter(now)) d = d.plusDays(1)
    due = d
  }
  if (g.unclear.containsMatchIn(rest)) unclear = true
  val category = g.categories.indexOfFirst { list -> list.any { rest.contains(" $it") } }.let { if (it < 0) 5 else it }
  val priority = if (take(" ${g.urgent}(?= )") != null) 2 else if (take(" ${g.important}(?= )") != null) 1 else 0
  var title = rest.replace(Regex("\\s+"), " ").trim()
  g.prefixes.forEach { title = title.removePrefix(it) }
  val at = (due ?: now.plusHours(1)).toInstant().toEpochMilli()
  return Task(title = title.replaceFirstChar { it.uppercase() }, category = category, dueAt = at, priority = priority, note = "", nag = 0, repeat = 0, lead = 0, nextAlarm = if (due == null || unclear) 0 else at)
}

private fun speechError(code: Int) = when (code) {
  SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> tr("Нет сети для распознавания")
  SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> tr("Не расслышал, повторите")
  SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> tr("Нет доступа к микрофону. Разрешите его в настройках приложения")
  else -> tr("Ошибка распознавания (%s)", code)
}

@Composable fun VoiceButton(result: (String) -> Unit) {
  val c = LocalContext.current
  val speech = grammar(appLang()).speech
  var state by remember { mutableIntStateOf(0) } // 0 ожидание, 1 запись, 2 разбор
  var error by remember { mutableStateOf<String?>(null) }
  val recognizer = remember { if (SpeechRecognizer.isRecognitionAvailable(c)) SpeechRecognizer.createSpeechRecognizer(c) else null }
  DisposableEffect(recognizer) { onDispose { recognizer?.destroy() } }
  fun listen() {
    val r = recognizer ?: run { error = tr("На телефоне нет службы распознавания речи"); return }
    r.setRecognitionListener(object : RecognitionListener {
      override fun onReadyForSpeech(p: Bundle?) {}
      override fun onBeginningOfSpeech() {}
      override fun onRmsChanged(v: Float) {}
      override fun onBufferReceived(b: ByteArray?) {}
      override fun onEndOfSpeech() { state = 2 }
      override fun onPartialResults(p: Bundle?) {}
      override fun onEvent(t: Int, p: Bundle?) {}
      override fun onError(e: Int) { state = 0; error = speechError(e) }
      override fun onResults(b: Bundle?) {
        state = 0
        val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        if (text.isNullOrBlank()) error = tr("Не расслышал, повторите") else result(text)
      }
    })
    state = 1
    r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      .putExtra(RecognizerIntent.EXTRA_LANGUAGE, speech))
  }
  val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
    if (it) listen() else error = speechError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
  }
  val wave by rememberInfiniteTransition(label = "voice").animateFloat(0f, 1f, infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "wave")
  val live = if (state == 1) wave else 0f
  Row(Modifier.glass(state != 0, 28.dp).clickable(onClickLabel = "Голосовой ввод") {
    when {
      state != 0 -> { recognizer?.cancel(); state = 0 }
      c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> listen()
      else -> permission.launch(Manifest.permission.RECORD_AUDIO)
    }
  }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.scale(1f + .12f * live).size(40.dp).glass(true, 20.dp), Alignment.Center) {
      if (state == 2) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else LineIcon(MIC)
    }
    Row(Modifier.padding(horizontal = 4.dp).height(24.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
      listOf(8, 14, 20, 12, 7).forEachIndexed { i, h ->
        Box(Modifier.width(2.dp).height((h * (1f - live * if (i % 2 == 0) .6f else -.2f)).dp).background(Gold))
      }
    }
    Text(listOf("Voice\nГолос", tr("Слушаю…"), tr("Разбор…"))[state], Modifier.padding(end = 8.dp),
      MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, lineHeight = 13.sp)
  }
  error?.let { AlertDialog({ error = null }, confirmButton = { TextButton({ error = null }) { Text(tr("Понятно")) } }, text = { Text(it) }) }
}
