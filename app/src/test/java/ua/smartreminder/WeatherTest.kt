package ua.smartreminder

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeatherTest {
  @Test fun dayWithoutValuesDoesNotBreakTheAnswer() {
    val w = parseWeather(JSONObject("""{"current":{"temperature_2m":2.4,"precipitation":0.0,"weather_code":3},
      "daily":{"time":["2026-12-30","2027-01-14"],"temperature_2m_min":[0.4,null],"temperature_2m_max":[4.6,null],
      "precipitation_probability_max":[10,null],"weather_code":[3,null]}}"""))
    assertEquals(2, w.now)
    assertEquals(setOf(LocalDate.of(2026, 12, 30)), w.days.keys)
    assertEquals(5, w.days.values.single().max)
  }
}
