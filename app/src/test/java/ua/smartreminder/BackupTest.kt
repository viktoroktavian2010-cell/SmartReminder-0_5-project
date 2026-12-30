package ua.smartreminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
  private val tasks = listOf(
    Task(title = "Оплатить \"свет\"", category = 3, dueAt = 1_800_000_000_000, note = "строка 1\nстрока 2", repeat = 3, createdAt = 1),
    Task(title = "Готово", category = 0, dueAt = 1_700_000_000_000, done = true, doneAt = 2, nextAlarm = 0, createdAt = 2))

  @Test fun roundTripKeepsEveryField() = assertEquals(tasks, decodeBackup(encodeBackup(tasks)))

  @Test fun brokenFileIsRejected() {
    listOf("", "[]", "{\"version\":2,\"tasks\":[]}", encodeBackup(listOf(tasks[0].copy(category = 99))))
      .forEach { assertThrows(Exception::class.java) { decodeBackup(it) } }
  }
}
