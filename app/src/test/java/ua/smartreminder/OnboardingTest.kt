package ua.smartreminder

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp")
class OnboardingTest {
  @get:Rule val rule = createComposeRule()

  @Test fun threeStepsAndSkip() {
    var finished = false
    rule.setContent { MaterialTheme(ObsidianColors) { Onboarding(true) { finished = true } } }
    rule.onNodeWithText("Чтобы напоминания приходили вовремя").assertExists()
    rule.onNodeWithText("Далее").performClick()
    rule.onNodeWithText("Проверим сигнал").assertExists()
    rule.onNodeWithText("Далее").performClick()
    rule.onNodeWithText("Первая задача").assertExists()
    rule.onNodeWithText("Пропустить").performClick()
    assertTrue(finished)
  }
}
