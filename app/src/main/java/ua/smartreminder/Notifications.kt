package ua.smartreminder
import android.app.*
import android.content.*
import java.text.SimpleDateFormat
import java.util.*

class AlarmReceiver : BroadcastReceiver() {
  override fun onReceive(c: Context, i: Intent) = async {
    val id = i.getIntExtra("id", 0)
    when (i.action) {
      "done" -> Reminders.done(c, id, i.getLongExtra("series", 0))
      "snooze" -> Reminders.later(c, id)
      "dismiss" -> Reminders.stop(c, id)
      "adaptive", "a_accept", "a_later", "a_skip" -> Adaptive.handle(c, i.action!!, id)
      else -> Reminders.fire(c, id) { t, n -> show(c, t, n) }
    }
  }
  private fun show(c: Context, t: Task, attempt: Int) {
    val nm = c.getSystemService(NotificationManager::class.java)
    val sound = createChannels(c)
    // повторы идут в тихий канал: без звука и вибрации
    val channel = if (attempt == 0) sound else "quiet".also {
      nm.createNotificationChannel(NotificationChannel(it, tr("Тихие повторы"), NotificationManager.IMPORTANCE_LOW))
      nm.cancel(t.id)
    }
    val open = PendingIntent.getActivity(c, t.id,
      Intent(c, MainActivity::class.java).putExtra("id", t.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun action(label: String, a: String) = Notification.Action.Builder(null, label, pending(c, t, a)).build()
    val time = SimpleDateFormat(if (t.lead > 0) "d MMMM, HH:mm" else "HH:mm", Locale.getDefault()).format(Date(t.dueAt))
    nm.notify(t.id, Notification.Builder(c, channel)
      .setSmallIcon(R.drawable.ic_bell)
      .setContentTitle(t.title).setContentText("$time · ${tr(categories[t.category])}")
      .setContentIntent(open).setDeleteIntent(pending(c, t, "dismiss")).setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true)
      .addAction(action(tr("Выполнено"), "done")).addAction(action(tr("Через 30 мин"), "snooze"))
      .build())
  }
}

val sounds = listOf("Колокольчики", "Мягкий колокол", "Системный", "Без звука")
fun prefs(c: Context) = c.getSharedPreferences("ui", Context.MODE_PRIVATE)

/** Android не меняет звук готового канала, поэтому на каждый набор настроек свой канал. */
fun createChannels(c: Context): String {
  applyLanguage(c)
  val nm = c.getSystemService(NotificationManager::class.java)
  val sound = prefs(c).getInt("sound", 0); val vib = prefs(c).getBoolean("vib", true)
  val id = "rem_${sound}_$vib"
  nm.notificationChannels.filter { it.id != id && it.id != "quiet" && it.id != "adaptive" && it.id != "alarm" }.forEach { nm.deleteNotificationChannel(it.id) }
  val uri = when (sound) {
    0 -> android.net.Uri.parse("android.resource://${c.packageName}/raw/notification_chime")
    1 -> android.net.Uri.parse("android.resource://${c.packageName}/raw/soft_bell")
    2 -> android.provider.Settings.System.DEFAULT_NOTIFICATION_URI
    else -> null
  }
  val attrs = android.media.AudioAttributes.Builder()
    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
  nm.createNotificationChannel(NotificationChannel(id, tr("Напоминания"), NotificationManager.IMPORTANCE_HIGH).apply {
    setSound(uri, attrs)
    enableVibration(vib)
    if (vib) vibrationPattern = longArrayOf(0, 400, 200, 400)
  })
  return id
}

fun testNotification(c: Context) {
  c.getSystemService(NotificationManager::class.java).notify(-1, Notification.Builder(c, createChannels(c))
    .setSmallIcon(R.drawable.ic_bell).setContentTitle(tr("Проверка напоминания")).setContentText(tr("Так будет звучать сигнал")).build())
}
