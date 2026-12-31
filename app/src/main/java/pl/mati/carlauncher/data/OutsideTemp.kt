package pl.mati.carlauncher.data

import kotlin.math.abs

/**
 * Temperatura zewnętrzna: czujnik auta (CAN) sprawdzany z pogodą w miejscu auta.
 * Gdy czujnik odbiega od pogody o ponad 4 °C (np. stałe 0 z CAN), uznajemy go za zepsuty i bierzemy pogodę –
 * wraca do łask dopiero, gdy zgodzi się z pogodą co do 2 °C (bez przeskakiwania 0 ↔ 6 °C).
 */
object OutsideTemp {
    @Volatile var sensorOk = true
        private set

    fun pick(car: Int?, weather: Int?): Int? {
        if (car == null) return weather
        if (weather == null) return if (sensorOk) car else null
        val diff = abs(car - weather)
        if (diff > 4) sensorOk = false else if (diff <= 2) sensorOk = true
        return if (sensorOk) car else weather
    }
}
