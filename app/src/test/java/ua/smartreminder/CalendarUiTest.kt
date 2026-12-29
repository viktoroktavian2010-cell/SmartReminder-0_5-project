package ua.smartreminder

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import java.time.*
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
    rule.onNodeWithText("+").performClick()
    rule.onNodeWithText("Новое событие").assertExists()
    rule.onNodeWithText(fmt("d MMMM yyyy, HH:mm", millis(day, 9))).assertExists()
  }
}
