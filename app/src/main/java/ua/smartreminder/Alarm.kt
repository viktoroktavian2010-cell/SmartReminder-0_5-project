package ua.smartreminder

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.ZonedDateTime

const val ALARM_CLOCK = "M12 6a7 7 0 1 0 0 14a7 7 0 1 0 0-14M12 9v4l2 2M3 7l4-4M21 7l-4-4M7 19l-2 2M17 19l2 2"

/** Один будильник. Время лежит в защищённой памяти устройства: она читается и до разблокировки. */
object WakeAlarm {
  private fun store(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("wake", Context.MODE_PRIVATE)
  /** 0 — будильник выключен. Время в прошлом означает, что он должен звонить. */
  fun at(c: Context) = store(c).getLong("at", 0)

  private fun next(hour: Int, minute: Int): Long {
    val now = ZonedDateTime.now()
    val t = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
    return (if (t.isAfter(now)) t else t.plusDays(1)).toInstant().toEpochMilli()
  }

  fun allowed(c: Context) = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

  private fun fire(c: Context) = PendingIntent.getBroadcast(c, 1, Intent(c, WakeReceiver::class.java).setAction("ring"),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

  private fun schedule(c: Context, at: Long) {
    if (!allowed(c)) return
    val show = PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    c.getSystemService(AlarmManager::class.java)
      .setAlarmClock(AlarmManager.AlarmClockInfo(maxOf(at, System.currentTimeMillis() + 1000), show), fire(c))
  }

  fun set(c: Context, hour: Int, minute: Int): Long {
    val at = next(hour, minute)
    store(c).edit().putLong("at", at).putInt("h", hour).putInt("m", minute).commit()
    schedule(c, at)
    return at
  }

  /** После перезагрузки, обновления приложения или смены времени. */
  fun restore(c: Context, zoneChanged: Boolean) {
    var at = at(c)
    if (at == 0L) return
    if (zoneChanged && at > System.currentTimeMillis()) {
      at = next(store(c).getInt("h", 0), store(c).getInt("m", 0))
      store(c).edit().putLong("at", at).commit()
    }
    schedule(c, at)
  }

  fun off(c: Context) {
    store(c).edit().putLong("at", 0).commit()
    c.getSystemService(AlarmManager::class.java).cancel(fire(c))
    c.stopService(Intent(c, RingService::class.java))
  }
}

/** До первой разблокировки настройки языка недоступны — тогда текст на русском. */
private fun word(c: Context, s: String): String {
  if (!c.getSystemService(UserManager::class.java).isUserUnlocked) return s
  applyLanguage(c)
  return tr(s)
}

class WakeReceiver : BroadcastReceiver() {
  override fun onReceive(c: Context, i: Intent) {
    when (i.action) {
      "ring" -> if (WakeAlarm.at(c) != 0L) c.startForegroundService(Intent(c, RingService::class.java))
      "off" -> WakeAlarm.off(c)
      else -> WakeAlarm.restore(c, i.action == Intent.ACTION_TIMEZONE_CHANGED)
    }
  }
}

class RingService : Service() {
  private var player: MediaPlayer? = null
  private var oldVolume = -1
  private val handler = Handler(Looper.getMainLooper())
  private val audio by lazy { getSystemService(AudioManager::class.java) }
  private val vibrator by lazy { getSystemService(Vibrator::class.java) }
  // раз в секунду возвращаем полную громкость, чтобы кнопки громкости не заглушили сигнал
  private val loud = object : Runnable {
    override fun run() {
      runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }
      handler.postDelayed(this, 1000)
    }
  }

  override fun onBind(i: Intent?): IBinder? = null

  override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
    if (Build.VERSION.SDK_INT >= 34) startForeground(7001, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
    else startForeground(7001, notification())
    if (WakeAlarm.at(this) == 0L) { stopSelf(); return START_NOT_STICKY }
    if (player == null) ring()
    return START_STICKY
  }

  private fun notification(): Notification {
    val nm = getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(NotificationChannel("alarm", word(this, "Будильник"), NotificationManager.IMPORTANCE_HIGH).apply {
      setSound(null, null)
    })
    val screen = PendingIntent.getActivity(this, 2, Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
      PendingIntent.FLAG_IMMUTABLE)
    val off = PendingIntent.getBroadcast(this, 3, Intent(this, WakeReceiver::class.java).setAction("off"), PendingIntent.FLAG_IMMUTABLE)
    return Notification.Builder(this, "alarm")
      .setSmallIcon(R.drawable.ic_bell)
      .setContentTitle(word(this, "Будильник")).setContentText(word(this, "Нажмите «Выключить», чтобы остановить"))
      .setCategory(Notification.CATEGORY_ALARM).setOngoing(true)
      .setContentIntent(screen).setFullScreenIntent(screen, true)
      .addAction(Notification.Action.Builder(null, word(this, "Выключить"), off).build())
      .build()
  }

  private fun ring() {
    oldVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
    loud.run()
    val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
      .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    // системный звук будильника, а если он недоступен — звук приложения
    val sounds = listOfNotNull(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
      Uri.parse("android.resource://$packageName/${R.raw.notification_chime}"))
    for (uri in sounds) {
      val p = MediaPlayer()
      try {
        p.setAudioAttributes(attrs)
        p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
        p.setDataSource(this, uri)
        p.isLooping = true
        p.prepare()
        p.start()
        player = p
        break
      } catch (e: Exception) { p.release() }
    }
    @Suppress("DEPRECATION")
    vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 500), 0), attrs)
  }

  override fun onDestroy() {
    handler.removeCallbacks(loud)
    player?.release(); player = null
    vibrator.cancel()
    if (oldVolume >= 0) runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0) }
    super.onDestroy()
  }
}

/** Экран поверх блокировки с одной кнопкой. */
class RingActivity : Activity() {
  override fun onCreate(s: Bundle?) {
    super.onCreate(s)
    if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
    else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    setContentView(LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(48, 48, 48, 48)
      setBackgroundColor(0xFF050608.toInt())
      addView(TextView(context).apply {
        text = word(context, "Будильник"); textSize = 40f; gravity = Gravity.CENTER; setTextColor(0xFFC9A966.toInt())
      })
      addView(Button(context).apply {
        text = word(context, "Выключить"); textSize = 28f; setPadding(48, 64, 48, 64)
        setOnClickListener { WakeAlarm.off(context); finish() }
      })
    })
  }
  override fun onResume() {
    super.onResume()
    if (WakeAlarm.at(this) == 0L) finish()
  }
}

/** Будильник в настройках. */
@Composable fun AlarmSettings() {
  val c = LocalContext.current
  var at by remember { mutableLongStateOf(WakeAlarm.at(c)) }
  var menu by remember { mutableStateOf(false) }
  LaunchedEffect(resumes) { at = WakeAlarm.at(c) }
  fun pick() {
    if (!WakeAlarm.allowed(c) && Build.VERSION.SDK_INT >= 31) {
      c.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${c.packageName}")))
      return
    }
    android.app.TimePickerDialog(c, { _, h, m ->
      at = WakeAlarm.set(c, h, m)
      android.widget.Toast.makeText(c, tr("Будильник: %s", fmt("d MMMM, HH:mm", at)), android.widget.Toast.LENGTH_LONG).show()
      // без этого разрешения экран будильника не откроется поверх блокировки
      if (Build.VERSION.SDK_INT >= 34 && !c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent())
        c.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${c.packageName}")))
    }, 7, 0, true).show()
  }
  Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { if (at == 0L) pick() else menu = true }, verticalAlignment = Alignment.CenterVertically) {
    LineIcon(ALARM_CLOCK, 28.dp)
    Text(tr("Будильник"), Modifier.weight(1f).padding(start = 12.dp))
    Text(if (at == 0L) tr("Настроить") else fmt("HH:mm", at), color = MaterialTheme.colorScheme.primary)
  }
  if (menu) AlertDialog(onDismissRequest = { menu = false },
    title = { Text(tr("Будильник: %s", fmt("d MMMM, HH:mm", at))) },
    confirmButton = { TextButton({ menu = false; pick() }) { Text(tr("Изменить")) } },
    dismissButton = { TextButton({ menu = false; WakeAlarm.off(c); at = 0 }) { Text(tr("Выключить")) } })
}
