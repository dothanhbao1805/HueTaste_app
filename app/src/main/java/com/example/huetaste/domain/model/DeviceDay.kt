package com.example.huetaste.domain.model

import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/** The phone's civil date. The Vietnamese lunar calendar uses UTC+7 for the new moon. */
internal class DeviceDay private constructor(val isoDate: String, private val julianDay: Int) {
    val lunarDay: Int
        get() {
            val k = floor((julianDay - 2415021.076998695) / 29.530588853).toInt()
            val next = newMoonDay(k + 1)
            val start = if (next > julianDay) newMoonDay(k) else next
            return julianDay - start + 1
        }

    companion object {
        fun today(): DeviceDay {
            val calendar = Calendar.getInstance(Locale.US)
            val year = calendar.get(Calendar.YEAR)
            val month = calendar.get(Calendar.MONTH) + 1
            val day = calendar.get(Calendar.DAY_OF_MONTH)
            val a = (14 - month) / 12
            val y = year + 4800 - a
            val m = month + 12 * a - 3
            val jd = day + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
            return DeviceDay(String.format(Locale.US, "%04d-%02d-%02d", year, month, day), jd)
        }

        // Hồ Ngọc Đức algorithm from backend app/core/am_lich.py. Only the day is needed.
        private fun newMoonDay(k: Int): Int {
            val t = k / 1236.85
            val t2 = t * t
            val t3 = t2 * t
            fun sine(degrees: Double) = sin(degrees * (PI / 180))
            val jd = 2415020.75933 + 29.53058868 * k + 0.0001178 * t2 - 0.000000155 * t3 +
                0.00033 * sine(166.56 + 132.87 * t - 0.009173 * t2)
            val m = 359.2242 + 29.10535608 * k - 0.0000333 * t2 - 0.00000347 * t3
            val moon = 306.0253 + 385.81691806 * k + 0.0107306 * t2 + 0.00001236 * t3
            val f = 21.2964 + 390.67050646 * k - 0.0016528 * t2 - 0.00000239 * t3
            var c = (0.1734 - 0.000393 * t) * sine(m) + 0.0021 * sine(2 * m)
            c -= 0.4068 * sine(moon) - 0.0161 * sine(2 * moon)
            c -= 0.0004 * sine(3 * moon)
            c += 0.0104 * sine(2 * f) - 0.0051 * sine(m + moon)
            c -= 0.0074 * sine(m - moon) - 0.0004 * sine(2 * f + m)
            c -= 0.0004 * sine(2 * f - m) + 0.0006 * sine(2 * f + moon)
            c += 0.0010 * sine(2 * f - moon) + 0.0005 * sine(2 * moon + m)
            val delta = if (t < -11) {
                0.001 + 0.000839 * t + 0.0002261 * t2 - 0.00000845 * t3 - 0.000000081 * t * t3
            } else {
                -0.000278 + 0.000265 * t + 0.000262 * t2
            }
            return floor(jd + c - delta + 0.5 + 7.0 / 24).toInt()
        }
    }
}
