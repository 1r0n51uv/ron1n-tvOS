package it.ron1n.tvos.widgets

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherTest {
    @Test fun `legge la risposta di Open-Meteo`() {
        val raw = """
            {"current":{"temperature_2m":12.6,"apparent_temperature":10.2,"weather_code":2,"is_day":0},
             "daily":{"time":["2026-12-16","2026-12-17"],"weather_code":[2,61],
                      "temperature_2m_max":[14.4,11.0],"temperature_2m_min":[6.5,5.0]}}
        """
        val w = WeatherRepository.parseOpenMeteo(Json.parseToJsonElement(raw).jsonObject, "Napoli")
        assertEquals(13, w.temp)
        assertEquals(10, w.feels)
        assertEquals(2, w.code)
        assertEquals(false, w.day)
        assertEquals(14, w.max)
        assertEquals(7, w.min)
        assertEquals(61, w.days[1].code)
    }
}
