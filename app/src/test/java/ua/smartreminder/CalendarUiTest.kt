package ua.smartreminder

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import java.time.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Настоящие касания по календарю: месяц, день и кнопка «+». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp")
class CalendarUiTest {
  @get:Rule val rule = createComposeRule()

  private fun millis(d: LocalDate, hour: Int) = d.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

  @Test fun monthDayAndAddReactToTouch() {
    // в тестовой среде нет SIM, поэтому страну задаём явно
    prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext()).edit().putString("country", "UA").commit()
    rule.setContent { MaterialTheme(ObsidianColors) { Home(0, true) {} } }
    rule.onNodeWithText("Календарь").performClick()
    val day = YearMonth.now().plusMonths(1).atDay(15)
    rule.onNodeWithText("›").performClick()
    rule.onNodeWithText(fmt("LLLL yyyy", millis(day.withDayOfMonth(1), 0))).assertExists()
    rule.onNodeWithText("15").performClick()
    // кнопка «+» стоит под сеткой дат по центру экрана шириной 400 dp
    val plus = rule.onNodeWithText("+").getUnclippedBoundsInRoot()
    assertEquals(200f, (plus.left + plus.right).value / 2, 2f)
    assertTrue(plus.top > rule.onNodeWithText("15").getUnclippedBoundsInRoot().bottom)
    // дальше время двигаем вручную: с полем ввода в окне тестовая среда не «успокаивается», поэтому смотрим на само окно
    rule.mainClock.autoAdvance = false
    rule.onNodeWithText("+").performClick()
    rule.mainClock.advanceTimeBy(1_000)
    // открылось окно нового события
    assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing == true)
  }

  @Test fun settingsOrder() {
    prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext()).edit().putString("country", "UA").commit()
    rule.setContent { MaterialTheme(ObsidianColors) { Home(0, true) {} } }
    rule.onNodeWithText("Светлая тема").assertDoesNotExist() // на главном экране переключателя нет
    rule.onNodeWithText("Настройки").performClick()
    fun top(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot().top
    val order = listOf("Вибрация", "Проверить сигнал", "Умные подсказки", "Регион", "Будильник", "Светлая тема", "Разрешения", "Работа без ограничений батареи")
    order.zipWithNext().forEach { (a, b) -> assertTrue("$a выше $b", top(a) < top(b)) }
    rule.onNodeWithText("GB").assertDoesNotExist()
  }

  @Test fun todayListIsAboveTheOtherBlocks() {
    prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext()).edit().putString("country", "UA").commit()
    rule.setContent { MaterialTheme(ObsidianColors) { Home(0, true, alert = "Уведомления выключены") {} } }
    fun top(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot().top
    val empty = top("Здесь пока пусто. Нажмите «Добавить»")
    assertTrue(top("Сегодня") < empty)
    assertTrue(empty < top("Уведомления выключены"))
    assertTrue(top("Уведомления выключены") < top("Звонки"))
  }
}
