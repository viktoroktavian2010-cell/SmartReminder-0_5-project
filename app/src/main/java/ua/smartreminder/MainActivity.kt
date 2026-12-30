package ua.smartreminder
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.*
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.lifecycleScope
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import java.time.*
fun fmt(p: String, t: Long) = SimpleDateFormat(p, Locale.getDefault()).format(Date(t))

var resumes by mutableIntStateOf(0)

class MainActivity : ComponentActivity() {
  private var warning by mutableStateOf<String?>(null)
  private var fix: Intent? = null
  override fun onResume() {
    applyLanguage(this)
    resumes++
    super.onResume()
    createChannels(this)
    if (WakeAlarm.at(this) in 1..System.currentTimeMillis()) startActivity(Intent(this, RingActivity::class.java))
    val pkg = android.net.Uri.parse("package:$packageName")
    when {
      !getSystemService(NotificationManager::class.java).areNotificationsEnabled() -> {
        warning = tr("Уведомления выключены. Нажмите, чтобы включить")
        fix = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
      }
      Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager::class.java).canScheduleExactAlarms() -> {
        warning = tr("Нет доступа к точным будильникам. Нажмите, чтобы разрешить")
        fix = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
      }
      else -> warning = null
    }
    lifecycleScope.launch {
      Reminders.restoreAll(applicationContext)
      if (prefs(applicationContext).getBoolean("sync", false)) syncCalendar(applicationContext)
    }
  }
  override fun onCreate(s: Bundle?) {
    super.onCreate(s)
    applyLanguage(this)
    Adaptive.log(this, "open")
    // на первом запуске разрешение спрашивает онбординг
    if (Build.VERSION.SDK_INT >= 33 && prefs(this).getBoolean("onboarded", false)) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    val focus = intent.getIntExtra("id", 0)
    if (focus != 0) lifecycleScope.launch { Reminders.stop(applicationContext, focus) }
    val prefs = getSharedPreferences("ui", MODE_PRIVATE)
    setContent {
      var dark by remember { mutableStateOf(prefs.getBoolean("dark", true)) }
      LaunchedEffect(dark) {
        val bar = SystemBarStyle.auto(0, 0) { dark }
        enableEdgeToEdge(bar, bar)
      }
      val colors = if (dark) ObsidianColors else PearlColors
      MaterialTheme(colors) { Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.background(appBackground()).safeDrawingPadding()) {
          NetStatus()
          var intro by remember { mutableStateOf<Boolean?>(null) }
          fun finish() { prefs.edit().putBoolean("onboarded", true).apply(); intro = false }
          LaunchedEffect(Unit) {
            // у кого уже есть задачи, тому онбординг не нужен
            if (prefs.getBoolean("onboarded", false) || Db.dao(applicationContext).all().isNotEmpty()) finish() else intro = true
          }
          when (intro) {
            true -> Onboarding(dark) { finish() }
            false -> Home(focus, dark, warning, { fix?.let { startActivity(it) } }) { dark = !dark; prefs.edit().putBoolean("dark", dark).apply() }
            null -> {}
          }
        }
      } }
    }
  }
}

fun day(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable fun Pick(items: List<String>, selected: Int, columns: Int, pick: (Int) -> Unit) =
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    items.indices.chunked(columns).forEach { row ->
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        row.forEach { i ->
          val on = i == selected
          Surface({ pick(i) }, Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface) {
            Box(Modifier.padding(6.dp), Alignment.Center) { Text(tr(items[i]), textAlign = TextAlign.Center, fontSize = 13.sp) }
          }
        }
      }
    }
  }

@Composable fun Home(focus: Int, dark: Boolean, alert: String? = null, onAlert: () -> Unit = {}, toggle: () -> Unit) {
  val c = LocalContext.current; val scope = rememberCoroutineScope()
  val all by remember { Db.dao(c).observe() }.collectAsState(emptyList())
  var tab by remember { mutableIntStateOf(if (focus != 0) 1 else 0) }
  var cat by remember { mutableIntStateOf(-1) }
  var calendar by remember { mutableStateOf(false) }
  var settings by remember { mutableStateOf(false) }
  val free = holidays()
  val speak = rememberSpeaker()
  var heard by remember { mutableStateOf<Part?>(null) }
  var asked by remember { mutableStateOf<Pair<Part, List<Task>>?>(null) } // задача и два варианта даты
  var queue by remember { mutableStateOf<List<Part>>(emptyList()) } // ещё не разобранные задачи из той же фразы
  fun remind(task: Task) {
    val time = System.currentTimeMillis()
    scope.launch { Reminders.add(c, task.copy(nextAlarm = alarmFor(task.dueAt, 0, time))) }
    Toast.makeText(c, tr("Напомним %s: %s", fmt("d MMMM, HH:mm", task.dueAt), task.title), Toast.LENGTH_LONG).show()
  }
  // задачи разбираются по очереди: понятные сохраняются сразу, на остальных открывается вопрос или форма
  fun nextPart() {
    while (queue.isNotEmpty()) {
      val part = queue.first()
      queue = queue.drop(1)
      val choices = voiceChoices(part.text, part.now, appLang())
      if (choices.size == 2 && choices[0].title.isNotBlank()) { asked = part to choices; return }
      val task = parseVoice(part.text, part.now, appLang())
      if (!part.unsureDay && task.title.isNotBlank() && task.nextAlarm > 0 && task.dueAt > System.currentTimeMillis()) remind(task)
      else { heard = part; return }
    }
  }
  var adding by remember { mutableStateOf(false) }
  var eventDay by remember { mutableStateOf<LocalDate?>(null) }
  var editing by remember { mutableStateOf<Task?>(null) }
  var month by remember { mutableStateOf(YearMonth.now()) }
  var chosen by remember { mutableStateOf(LocalDate.now()) }
  // раз в 15 секунд обновляем время, чтобы просрочка отмечалась и на открытом экране
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(all) { while (true) { now = System.currentTimeMillis(); delay(15_000) } }
  val today = LocalDate.now()
  val muted = MaterialTheme.colorScheme.onSurfaceVariant
  val shown = if (calendar) all.filter { day(it.dueAt) == chosen }
    else all.filter { cat < 0 || it.category == cat }.filter {
      when (tab) { 0 -> day(it.dueAt) == today; 1 -> !it.done; 2 -> !it.done && it.dueAt < now; else -> it.done }
    }.sortedByDescending { it.id == focus }
  BackHandler(calendar) { calendar = false }
  Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 168.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(Modifier.fillMaxWidth().glass(r = 28.dp).border(1.5.dp, Brush.linearGradient(listOf(Color(0xFFEBD9A8), Gold, Color(0xFF6E5A2E), Gold)), RoundedCornerShape(28.dp)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f)) {
              Row { Text("Smart", fontSize = 16.sp, softWrap = false); Box(Modifier.size(5.dp).background(Gold, RoundedCornerShape(3.dp))) }
              Text("Reminder", fontSize = 16.sp, softWrap = false)
            }
            WeatherButton()
            VoiceButton { phrase ->
              val query = parseQuery(phrase, LocalDate.now(), appLang())
              if (query != null) {
                scope.launch {
                  // прогноз всегда для выбранного города, поэтому называем его
                  val city = if (query.weather) tr(prefs(c).getString("city", "Одесса")!!) + ". " else ""
                  speak(city + answer(query, Db.dao(c).active(), loadWeather(c), System.currentTimeMillis(), lang = appLang()))
                }
                return@VoiceButton
              }
              queue = splitTasks(phrase, lang = appLang())
              nextPart()
            }
          }
          if (!calendar) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            listOf("Сегодня", "Активные", "Истекло", tr("Готово")).forEachIndexed { i, name ->
              Box(Modifier.glass(tab == i, 24.dp).clickable { tab = i }.heightIn(min = 48.dp).padding(horizontal = 18.dp), Alignment.Center) { Text(tr(name)) }
            }
          }
        }
      }
      if (calendar) item {
        val first = YearMonth.now(); val last = today.plusYears(1)
        Column(Modifier.glass().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          TextButton({ month = month.minusMonths(1) }, enabled = month > first) { Text("‹", fontSize = 26.sp) }
          Text(fmt("LLLL yyyy", month.atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()),
            Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 18.sp)
          TextButton({ month = month.plusMonths(1) }, enabled = month < YearMonth.from(last)) { Text("›", fontSize = 26.sp) }
        }
        Row { tr("Пн Вт Ср Чт Пт Сб Вс").split(" ").forEach { Text(it, Modifier.weight(1f), if (it in listOf("Сб", "Вс", "Нд", "Sa", "Su")) weekendColor() else muted, textAlign = TextAlign.Center) } }
        val cells = List(month.atDay(1).dayOfWeek.value - 1) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        cells.chunked(7).forEach { week ->
          Row {
            (week + List(7 - week.size) { null }).forEach { d ->
              Box(Modifier.weight(1f).heightIn(min = 48.dp)
                .background(if (d == chosen) MaterialTheme.colorScheme.primary.copy(alpha = .22f) else Color.Transparent, RoundedCornerShape(12.dp))
                .border(1.dp, if (d == today) Gold else if (d in free) MaterialTheme.colorScheme.error else Color.Transparent, RoundedCornerShape(12.dp))
                .clickable(d != null && d <= last) {
                  if (d!! >= today) chosen = d
                  else Toast.makeText(c, tr("Это время уже прошло"), Toast.LENGTH_SHORT).show()
                }, Alignment.Center) {
                if (d != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Text("${d.dayOfMonth}", color = if (d < today || d > last) muted.copy(alpha = .4f) else if (d.dayOfWeek.value >= 6) weekendColor() else MaterialTheme.colorScheme.onSurface)
                  Text(if (all.any { !it.done && day(it.dueAt) == d }) "•" else " ", color = MaterialTheme.colorScheme.error, lineHeight = 10.sp)
                }
              }
            }
          }
        }
        }
      }
      // в календаре кнопка стоит по центру сразу под сеткой дат
      if (calendar) item {
        Box(Modifier.fillMaxWidth().padding(top = 4.dp), Alignment.Center) { AddButton { eventDay = chosen; adding = true } }
      }
      if (calendar) free[chosen]?.let { name -> item { Text("★ $name", color = MaterialTheme.colorScheme.primary) } }
      if (shown.isEmpty()) item { Text(if (calendar) tr("На этот день событий нет") else tr("Здесь пока пусто. Нажмите «Добавить»"), color = muted) }
      items(shown, key = { it.id }) { t ->
        var menu by remember { mutableStateOf(false) }
        val overdue = !t.done && t.dueAt < now
        Card(Modifier.pointerInput(t.id) {
          var x = 0f
          detectHorizontalDragGestures(onDragStart = { x = 0f }, onDragEnd = {
            if (kotlin.math.abs(x) > 80.dp.toPx()) scope.launch {
              Reminders.stop(c, t.id); Toast.makeText(c, tr("Повторы отключены"), Toast.LENGTH_SHORT).show()
            }
          }) { _, d -> x += d }
        }.glass().then(if (overdue) Modifier.border(1.5.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(20.dp)) else Modifier), colors = CardDefaults.cardColors(Color.Transparent)) {
          Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(t.done, { scope.launch { if (t.done) Reminders.restore(c, t.id) else Reminders.done(c, t.id, t.seriesAt) } })
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
              Text(listOf("", "❗ ", "‼️ ")[t.priority] + t.title, fontSize = 17.sp,
                textDecoration = if (t.done) TextDecoration.LineThrough else null)
              Text("${fmt("d MMM, HH:mm", t.dueAt)}, ${tr(categories[t.category])}" + if (t.lead > 0) tr(". Напомним за день") else "",
                color = if (overdue) MaterialTheme.colorScheme.error else muted, fontSize = 13.sp)
              if (t.note.isNotBlank()) Text(t.note, color = muted, fontSize = 13.sp)
            }
            Box {
              TextButton({ menu = true }) { Text("⋮", fontSize = 20.sp) }
              DropdownMenu(menu, { menu = false }) {
                if (!t.done) {
                  DropdownMenuItem({ Text(tr("Изменить")) }, { menu = false; editing = t })
                  DropdownMenuItem({ Text(tr("Перенести")) }, { menu = false; pickDateTime(c, t.dueAt, dark) { scope.launch { Reminders.snooze(c, t.id, it) } } })
                }
                DropdownMenuItem({ Text(tr("Удалить")) }, { menu = false; scope.launch { Reminders.delete(c, t.id) } })
              }
            }
          }
        }
      }
      // под списком дел, по важности: выключенные уведомления, категории (первыми звонки), подсказки, дата
      alert?.let { text -> item { TextButton(onAlert, Modifier.fillMaxWidth().glass()) { Text(text) } } }
      if (!calendar) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            categories.indices.chunked(2).forEach { row ->
              Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { i ->
                  Column(Modifier.weight(1f).glass(cat == i).clickable { cat = if (cat == i) -1 else i }.padding(16.dp),
                    Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                    LineIcon(categoryIcons[i], 32.dp)
                    Text(tr(categories[i].substringAfter(" ")))
                    Text("${all.count { !it.done && it.category == i }}", color = muted, fontSize = 13.sp)
                  }
                }
              }
            }
          }
        }
        item { AssistantCard(all) }
        item { Adaptive.Card() }
        item {
          Row(Modifier.fillMaxWidth().glass().clickable { calendar = true }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            LineIcon(CAL, 30.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
              Text(fmt("EEEE, d MMMM", now))
              Text(tr("Задач на сегодня: %s", all.count { !it.done && day(it.dueAt) == today }), color = muted, fontSize = 13.sp)
            }
            Text("›", color = MaterialTheme.colorScheme.primary, fontSize = 26.sp)
          }
        }
      }
    }
    if (!calendar) AddButton(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 92.dp)) { eventDay = null; adding = true }
    Row(Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().glass(r = 28.dp)) {
      listOf(Triple(HOME, "Главная", !calendar), Triple(CAL, "Календарь", calendar), Triple(GEAR, tr("Настройки"), false)).forEachIndexed { i, (icon, name, on) ->
        Column(Modifier.weight(1f).clickable { if (i == 2) settings = true else calendar = i == 1 }.padding(8.dp),
          horizontalAlignment = Alignment.CenterHorizontally) {
          LineIcon(icon, color = if (on) MaterialTheme.colorScheme.primary else muted)
          Text(tr(name), fontSize = 12.sp, color = if (on) MaterialTheme.colorScheme.primary else muted)
        }
      }
    }
  }
  if (settings) SettingsDialog(dark, toggle) { settings = false }
  asked?.let { (part, choices) ->
    val (first, second) = choices.map { fmt("EEEE, d MMMM, HH:mm", it.dueAt) }
    AlertDialog({ asked = null; nextPart() },
      title = { Text(choices[0].title) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(tr("Когда: %s или %s?", first, second))
          choices.forEach { task ->
            OutlinedButton({ asked = null; remind(task); nextPart() }, Modifier.fillMaxWidth()) { Text(fmt("EEEE, d MMMM, HH:mm", task.dueAt)) }
          }
        }
      },
      confirmButton = { TextButton({ asked = null; heard = part }) { Text(tr("Другая дата")) } },
      dismissButton = { TextButton({ asked = null; nextPart() }) { Text(tr("Отмена")) } })
  }
  heard?.let { part ->
    key(part) {
      val draft = remember { parseVoice(part.text, part.now, appLang()) }
      AddDialog(null, draft.category, dark, { heard = null; nextPart() }, draft) { scope.launch { Reminders.add(c, it) }; heard = null; nextPart() }
    }
  }
  if (adding) AddDialog(eventDay, maxOf(cat, 0), dark, { adding = false }) { scope.launch { Reminders.add(c, it) }; adding = false }
  editing?.let { old ->
    AddDialog(null, old.category, dark, { editing = null }, edit = old) {
      scope.launch { Reminders.edit(c, it, moved = it.dueAt != old.dueAt || it.repeat != old.repeat) }
      editing = null
    }
  }
}

@Composable fun AddButton(modifier: Modifier = Modifier, click: () -> Unit) =
  Box(modifier.size(60.dp)
    .shadow(12.dp, RoundedCornerShape(30.dp))
    .background(Brush.linearGradient(listOf(Color(0xFFF1E2B8), Gold, Color(0xFF7D6432))), RoundedCornerShape(30.dp))
    .clickable(onClickLabel = tr("Добавить"), onClick = click), Alignment.Center) {
    Text("+", color = Color.Black, fontSize = 32.sp)
  }

fun pickDateTime(c: android.content.Context, from: Long, dark: Boolean, result: (Long) -> Unit) {
  val style = if (dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
  val k = Calendar.getInstance().apply { timeInMillis = from }
  DatePickerDialog(c, style, { _, y, m, d ->
    TimePickerDialog(c, style, { _, h, min ->
      k.set(y, m, d, h, min, 0); k.set(Calendar.MILLISECOND, 0)
      if (k.timeInMillis > System.currentTimeMillis()) result(k.timeInMillis)
      else Toast.makeText(c, tr("Выберите время в будущем"), Toast.LENGTH_SHORT).show()
    }, k[Calendar.HOUR_OF_DAY], k[Calendar.MINUTE], true).show()
  }, k[Calendar.YEAR], k[Calendar.MONTH], k[Calendar.DAY_OF_MONTH]).apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
}

@Composable fun AddDialog(event: LocalDate?, start: Int, dark: Boolean, close: () -> Unit, draft: Task? = null, edit: Task? = null, save: (Task) -> Unit) {
  val c = LocalContext.current
  var title by remember { mutableStateOf(edit?.title ?: draft?.title ?: "") }; var note by remember { mutableStateOf(edit?.note ?: "") }
  var cat by remember { mutableIntStateOf(start) }; var pr by remember { mutableIntStateOf(edit?.priority ?: draft?.priority ?: 0) }
  var rep by remember { mutableIntStateOf(edit?.repeat ?: 0) }
  var chosenByUser by remember { mutableStateOf(edit != null) }
  LaunchedEffect(title) { if (!chosenByUser) autoCategory(title)?.let { cat = it } }
  var due by remember {
    val soon = System.currentTimeMillis() / 60_000 * 60_000 + 3_600_000
    val morning = event?.atTime(9, 0)?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
    mutableLongStateOf(edit?.dueAt ?: draft?.dueAt ?: if (morning != null && morning > System.currentTimeMillis()) morning else soon)
  }
  AlertDialog(close,
    title = { Text(tr(if (edit != null) "Изменить" else if (draft != null) tr("Проверьте черновик") else if (event != null) tr("Новое событие") else tr("Новая задача"))) },
    confirmButton = { TextButton({
      val now = System.currentTimeMillis()
      val lead = if (event != null) 1 else 0
      // только текст: время и расписание остаются прежними, даже если срок уже прошёл
      if (edit != null && due == edit.dueAt && rep == edit.repeat)
        save(edit.copy(title = title.trim(), category = cat, priority = pr, note = note))
      else if (due <= now) Toast.makeText(c, tr("Это время уже прошло"), Toast.LENGTH_SHORT).show()
      else if (edit != null) save(edit.copy(title = title.trim(), category = cat, priority = pr, note = note, repeat = rep,
        dueAt = due, anchor = due, seriesAt = due, nextAlarm = alarmFor(due, edit.lead, now)))
      else save(Task(title = title.trim(), category = cat, dueAt = due, priority = pr, note = note, nag = 0,
        repeat = if (event != null) 0 else rep, lead = lead, nextAlarm = alarmFor(due, lead, now)))
    }, enabled = title.isNotBlank()) { Text(tr("Сохранить")) } },
    dismissButton = { TextButton(close) { Text(tr("Отмена")) } },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(title, { title = it }, label = { Text(tr("Название")) })
        OutlinedButton({ pickDateTime(c, due, dark) { due = it } }, Modifier.fillMaxWidth()) { Text(fmt("d MMMM yyyy, HH:mm", due)) }
        if (event != null) Text(tr("Напомним один раз: за день до даты. Если до неё меньше суток, то в назначенное время."), fontSize = 13.sp)
        Pick(categories, cat, 2) { cat = it; chosenByUser = true }
        if (event == null && (edit == null || edit.lead == 0)) { Text(tr("Повтор")); Pick(listOf("Нет", "День", "Неделя", "Месяц"), rep, 2) { rep = it } }
        Pick(listOf("Обычный", "Важный", "Срочный"), pr, 3) { pr = it }
        OutlinedTextField(note, { note = it }, label = { Text(tr("Заметка")) })
      }
    })
}

@Composable fun SettingsDialog(dark: Boolean, toggle: () -> Unit, close: () -> Unit) {
  val c = LocalContext.current
  var sound by remember { mutableIntStateOf(prefs(c).getInt("sound", 0)) }
  var vib by remember { mutableStateOf(prefs(c).getBoolean("vib", true)) }
  resumes // обновить статусы после возврата из настроек Android
  val pkg = android.net.Uri.parse("package:${c.packageName}")
  val notify = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
  val exact = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
  val battery = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
  fun app(action: String) = Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
  @Composable fun status(name: String, ok: Boolean, open: Intent) =
    TextButton({ c.startActivity(open) }, Modifier.fillMaxWidth()) {
      Text(tr(name), Modifier.weight(1f)); Text(if (ok) "✓" else tr("Настроить"))
    }
  AlertDialog(close,
    modifier = Modifier.border(1.dp, Gold, RoundedCornerShape(28.dp)),
    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = .96f),
    titleContentColor = MaterialTheme.colorScheme.primary,
    title = { Text(tr("Настройки")) },
    confirmButton = { TextButton(close) { Text(tr("Готово")) } },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Text(tr("Уведомления"), color = MaterialTheme.colorScheme.primary)
        status(tr("Уведомления Android"), notify, app(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
        Text(tr("Звук"))
        Pick(sounds, sound, 2) { sound = it; prefs(c).edit().putInt("sound", it).apply(); createChannels(c) }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(tr("Вибрация"), Modifier.weight(1f))
          Switch(vib, { vib = it; prefs(c).edit().putBoolean("vib", it).apply(); createChannels(c) })
        }
        OutlinedButton({ testNotification(c) }, Modifier.fillMaxWidth()) { Text(tr("Проверить сигнал")) }
        Adaptive.Settings()
        RegionSettings()
        VolumeControl()
        CalendarSyncButton()
        AlarmSettings()
        BackupSettings()
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(tr("Светлая тема"), Modifier.weight(1f))
          Switch(!dark, { toggle() })
        }
        Text(tr("Разрешения"))
        status(tr("Точное время"), exact, if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
          else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        // название длинное, поэтому кнопка стоит под ним
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
          Text(tr("Работа без ограничений батареи"), color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
          TextButton({ c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) { Text(if (battery) "✓" else tr("Настроить")) }
        }
      }
    })
}
