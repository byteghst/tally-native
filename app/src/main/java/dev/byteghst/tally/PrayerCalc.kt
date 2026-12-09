package dev.byteghst.tally

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

// ---------------------------------------------------------------------------
// Prayer times, calculated on the device (no internet, no account). This is a line-for-line port of the
// calculation the web app gets from the `adhan` package (Jean Meeus' solar algorithms), set up exactly as
// the web app sets it up (src/lib/prayer/times.ts in Tally-Exam-Tracker-V01-Upgraded-):
//  - University of Islamic Sciences, Karachi method: Fajr and Isha at 18 degrees, +1 minute on Dhuhr, Hanafi Asr (shadow = 2);
//  - every time rounded to the nearest minute (adhan's default);
//  - Islamic Foundation Bangladesh rules: +3 minutes on Fajr, Dhuhr and Maghrib; no prayer for 24 minutes
//    after sunrise, for the 6 minutes before Dhuhr and for the 24 minutes before sunset.
// ---------------------------------------------------------------------------

/** The time zone everything is calculated and shown in. All cities are in Bangladesh. */
val PrayerZone: ZoneId = ZoneId.of("Asia/Dhaka")

enum class Prayer(val id: String, val label: String) {
    Fajr("fajr", "Fajr"),
    Dhuhr("dhuhr", "Dhuhr"),
    Asr("asr", "Asr"),
    Maghrib("maghrib", "Maghrib"),
    Isha("isha", "Isha");

    companion object {
        fun byId(id: String): Prayer? = entries.firstOrNull { it.id == id }
    }
}

/** One prayer's time limit, as epoch milliseconds: it begins at [start] and runs out at [end]. */
class PrayerWindow(val prayer: Prayer, val start: Long, val end: Long)

/** A stretch of the day when praying is not allowed. */
class ProhibitedWindow(val key: String, val name: String, val start: Long, val end: Long, val detail: String)

class DayPrayers(
    /** Fajr, Dhuhr, Asr, Maghrib, Isha. Isha runs until the next day's Fajr. */
    val windows: List<PrayerWindow>,
    /** When the previous night's Isha began (it is still running between midnight and Fajr). */
    val prevIshaStart: Long,
    val prohibited: List<ProhibitedWindow>
)

class BdCity(val name: String, val lat: Double, val lng: Double)

const val DEFAULT_CITY = "Dhaka"

/** The districts of Bangladesh with approximate coordinates (same list as the web app). */
val BD_CITIES: List<BdCity> = listOf(
    BdCity("Bagerhat", 22.65, 89.79),
    BdCity("Bandarban", 22.2, 92.22),
    BdCity("Barguna", 22.15, 90.13),
    BdCity("Barishal", 22.7, 90.37),
    BdCity("Bhola", 22.69, 90.65),
    BdCity("Bogura", 24.85, 89.37),
    BdCity("Brahmanbaria", 23.96, 91.11),
    BdCity("Chandpur", 23.23, 90.67),
    BdCity("Chapainawabganj", 24.6, 88.28),
    BdCity("Chattogram", 22.36, 91.78),
    BdCity("Chuadanga", 23.64, 88.85),
    BdCity("Cox's Bazar", 21.43, 91.98),
    BdCity("Cumilla", 23.46, 91.18),
    BdCity("Dhaka", 23.81, 90.41),
    BdCity("Dinajpur", 25.63, 88.64),
    BdCity("Faridpur", 23.6, 89.84),
    BdCity("Feni", 23.02, 91.4),
    BdCity("Gaibandha", 25.33, 89.53),
    BdCity("Gazipur", 24.0, 90.42),
    BdCity("Gopalganj", 23.01, 89.83),
    BdCity("Habiganj", 24.38, 91.42),
    BdCity("Jamalpur", 24.92, 89.94),
    BdCity("Jashore", 23.17, 89.21),
    BdCity("Jhalokati", 22.64, 90.2),
    BdCity("Jhenaidah", 23.54, 89.17),
    BdCity("Joypurhat", 25.1, 89.02),
    BdCity("Khagrachhari", 23.12, 91.98),
    BdCity("Khulna", 22.82, 89.55),
    BdCity("Kishoreganj", 24.43, 90.78),
    BdCity("Kurigram", 25.81, 89.64),
    BdCity("Kushtia", 23.9, 89.12),
    BdCity("Lakshmipur", 22.94, 90.84),
    BdCity("Lalmonirhat", 25.99, 89.45),
    BdCity("Madaripur", 23.17, 90.2),
    BdCity("Magura", 23.49, 89.42),
    BdCity("Manikganj", 23.86, 90.0),
    BdCity("Meherpur", 23.76, 88.63),
    BdCity("Moulvibazar", 24.48, 91.77),
    BdCity("Munshiganj", 23.55, 90.53),
    BdCity("Mymensingh", 24.75, 90.41),
    BdCity("Naogaon", 24.8, 88.94),
    BdCity("Narail", 23.17, 89.5),
    BdCity("Narayanganj", 23.63, 90.5),
    BdCity("Narsingdi", 23.92, 90.72),
    BdCity("Natore", 24.41, 89.0),
    BdCity("Netrokona", 24.87, 90.73),
    BdCity("Nilphamari", 25.93, 88.86),
    BdCity("Noakhali", 22.87, 91.1),
    BdCity("Pabna", 24.0, 89.23),
    BdCity("Panchagarh", 26.34, 88.55),
    BdCity("Patuakhali", 22.36, 90.33),
    BdCity("Pirojpur", 22.58, 89.97),
    BdCity("Rajbari", 23.76, 89.64),
    BdCity("Rajshahi", 24.37, 88.6),
    BdCity("Rangamati", 22.65, 92.17),
    BdCity("Rangpur", 25.75, 89.25),
    BdCity("Satkhira", 22.72, 89.07),
    BdCity("Shariatpur", 23.24, 90.43),
    BdCity("Sherpur", 25.02, 90.02),
    BdCity("Sirajganj", 24.45, 89.7),
    BdCity("Sunamganj", 25.07, 91.4),
    BdCity("Sylhet", 24.9, 91.87),
    BdCity("Tangail", 24.25, 89.92),
    BdCity("Thakurgaon", 26.03, 88.46)
)

fun findCity(name: String): BdCity =
    BD_CITIES.firstOrNull { it.name == name } ?: BD_CITIES.first { it.name == DEFAULT_CITY }

object PrayerCalc {
    const val PRECAUTION_MIN = 3
    const val AFTER_SUNRISE_MIN = 24
    const val BEFORE_DHUHR_MIN = 6
    const val BEFORE_SUNSET_MIN = 24
    private const val FAJR_ANGLE = 18.0
    private const val ISHA_ANGLE = 18.0
    private const val HANAFI_SHADOW = 2.0
    private const val SOLAR_ALTITUDE = -50.0 / 60.0
    private const val MIN = 60_000L

    // ------------------------------------------------------------------ astronomy

    private fun rad(d: Double) = d * PI / 180.0
    private fun deg(r: Double) = r * 180.0 / PI

    private fun unwind(a: Double): Double {
        val v = a % 360.0
        return if (v < 0) v + 360.0 else v
    }

    private fun quadrantShift(a: Double): Double =
        if (a >= -180 && a <= 180) a else a - 360 * floor(a / 360 + 0.5)

    private fun normalizeToScale(n: Double, max: Double) = n - max * floor(n / max)

    private fun julianDay(year: Int, month: Int, day: Int): Double {
        val y = if (month > 2) year else year - 1
        val m = if (month > 2) month else month + 12
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4)
        val i0 = floor(365.25 * (y + 4716))
        val i1 = floor(30.6001 * (m + 1))
        return i0 + i1 + day + b - 1524.5
    }

    private fun meanSolarLongitude(t: Double) = unwind(280.4664567 + 36000.76983 * t + 0.0003032 * t * t)
    private fun meanLunarLongitude(t: Double) = unwind(218.3165 + 481267.8813 * t)
    private fun ascendingLunarNode(t: Double) =
        unwind(125.04452 - 1934.136261 * t + 0.0020708 * t * t + t * t * t / 450000)

    private fun meanSolarAnomaly(t: Double) = unwind(357.52911 + 35999.05029 * t - 0.0001537 * t * t)

    private fun equationOfTheCenter(t: Double, m: Double): Double {
        val mr = rad(m)
        val t1 = (1.914602 - 0.004817 * t - 0.000014 * t * t) * sin(mr)
        val t2 = (0.019993 - 0.000101 * t) * sin(2 * mr)
        val t3 = 0.000289 * sin(3 * mr)
        return t1 + t2 + t3
    }

    private fun apparentSolarLongitude(t: Double, l0: Double): Double {
        val longitude = l0 + equationOfTheCenter(t, meanSolarAnomaly(t))
        val omega = 125.04 - 1934.136 * t
        return unwind(longitude - 0.00569 - 0.00478 * sin(rad(omega)))
    }

    private fun meanObliquity(t: Double) =
        23.439291 - 0.013004167 * t - 0.0000001639 * t * t + 0.0000005036 * t * t * t

    private fun apparentObliquity(t: Double, e0: Double) = e0 + 0.00256 * cos(rad(125.04 - 1934.136 * t))

    private fun meanSiderealTime(t: Double): Double {
        val jd = t * 36525 + 2451545.0
        return unwind(280.46061837 + 360.98564736629 * (jd - 2451545) + 0.000387933 * t * t - t * t * t / 38710000)
    }

    private fun nutationInLongitude(l0: Double, lp: Double, omega: Double): Double {
        val t1 = (-17.2 / 3600) * sin(rad(omega))
        val t2 = (1.32 / 3600) * sin(2 * rad(l0))
        val t3 = (0.23 / 3600) * sin(2 * rad(lp))
        val t4 = (0.21 / 3600) * sin(2 * rad(omega))
        return t1 - t2 - t3 + t4
    }

    private fun nutationInObliquity(l0: Double, lp: Double, omega: Double): Double {
        val t1 = (9.2 / 3600) * cos(rad(omega))
        val t2 = (0.57 / 3600) * cos(2 * rad(l0))
        val t3 = (0.10 / 3600) * cos(2 * rad(lp))
        val t4 = (0.09 / 3600) * cos(2 * rad(omega))
        return t1 + t2 + t3 - t4
    }

    private class Solar(jd: Double) {
        val declination: Double
        val rightAscension: Double
        val siderealTime: Double

        init {
            val t = (jd - 2451545.0) / 36525.0
            val l0 = meanSolarLongitude(t)
            val lp = meanLunarLongitude(t)
            val omega = ascendingLunarNode(t)
            val lambda = rad(unwind(apparentSolarLongitude(t, l0)))
            val theta0 = meanSiderealTime(t)
            val dPsi = nutationInLongitude(l0, lp, omega)
            val dEps = nutationInObliquity(l0, lp, omega)
            val eps0 = meanObliquity(t)
            val epsApp = rad(apparentObliquity(t, eps0))
            declination = deg(asin(sin(epsApp) * sin(lambda)))
            rightAscension = unwind(deg(atan2(cos(epsApp) * sin(lambda), cos(lambda))))
            siderealTime = theta0 + (dPsi * 3600 * cos(rad(meanObliquity(t) + dEps))) / 3600
        }
    }

    private fun interpolate(y2: Double, y1: Double, y3: Double, n: Double): Double {
        val a = y2 - y1
        val b = y3 - y2
        val c = b - a
        return y2 + n / 2 * (a + b + n * c)
    }

    private fun interpolateAngles(y2: Double, y1: Double, y3: Double, n: Double): Double {
        val a = unwind(y2 - y1)
        val b = unwind(y3 - y2)
        val c = b - a
        return y2 + n / 2 * (a + b + n * c)
    }

    private fun altitude(phi: Double, delta: Double, h: Double): Double =
        deg(asin(sin(rad(phi)) * sin(rad(delta)) + cos(rad(phi)) * cos(rad(delta)) * cos(rad(h))))

    private class SolarTime(date: LocalDate, val lat: Double, val lng: Double) {
        private val jd = julianDay(date.year, date.monthValue, date.dayOfMonth)
        private val solar = Solar(jd)
        private val prev = Solar(jd - 1)
        private val next = Solar(jd + 1)
        private val approxTransit =
            normalizeToScale((solar.rightAscension + (lng * -1) - solar.siderealTime) / 360.0, 1.0)

        val transit: Double

        init {
            val lw = lng * -1
            val theta = unwind(solar.siderealTime + 360.985647 * approxTransit)
            val alpha = unwind(interpolateAngles(solar.rightAscension, prev.rightAscension, next.rightAscension, approxTransit))
            val h = quadrantShift(theta - lw - alpha)
            transit = (approxTransit + h / -360.0) * 24
        }

        val sunrise get() = hourAngle(SOLAR_ALTITUDE, false)
        val sunset get() = hourAngle(SOLAR_ALTITUDE, true)

        fun hourAngle(h0: Double, afterTransit: Boolean): Double {
            val lw = lng * -1
            val term1 = sin(rad(h0)) - sin(rad(lat)) * sin(rad(solar.declination))
            val term2 = cos(rad(lat)) * cos(rad(solar.declination))
            val bigH0 = deg(acos(term1 / term2))
            val m = if (afterTransit) approxTransit + bigH0 / 360.0 else approxTransit - bigH0 / 360.0
            val theta = unwind(solar.siderealTime + 360.985647 * m)
            val alpha = unwind(interpolateAngles(solar.rightAscension, prev.rightAscension, next.rightAscension, m))
            val delta = interpolate(solar.declination, prev.declination, next.declination, m)
            val bigH = theta - lw - alpha
            val h = altitude(lat, delta, bigH)
            val dm = (h - h0) / (360 * cos(rad(delta)) * cos(rad(lat)) * sin(rad(bigH)))
            return (m + dm) * 24
        }

        fun afternoon(shadow: Double): Double {
            val tangent = abs(lat - solar.declination)
            val inverse = shadow + tan(rad(tangent))
            return hourAngle(deg(atan(1.0 / inverse)), true)
        }
    }

    /** Hours since UTC midnight of [date] (can be negative) to epoch milliseconds, the way adhan's TimeComponents does. */
    private fun utcMs(date: LocalDate, num: Double): Long {
        val hours = floor(num)
        val minutes = floor((num - hours) * 60)
        val seconds = floor((num - (hours + minutes / 60)) * 60 * 60)
        val base = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        return base + ((hours * 3600 + minutes * 60 + seconds) * 1000).toLong()
    }

    /** adhan's default rounding: to the nearest minute. */
    private fun roundMinute(ms: Long): Long {
        val sec = (((ms / 1000) % 60) + 60) % 60
        val offset = if (sec >= 30) 60 - sec else -sec
        return ms + offset * 1000
    }

    /** One day's raw times (adhan's PrayerTimes with the Karachi method and Hanafi Asr). */
    class Raw(val fajr: Long, val sunrise: Long, val dhuhr: Long, val asr: Long, val sunset: Long, val isha: Long)

    fun raw(date: LocalDate, lat: Double, lng: Double): Raw {
        val s = SolarTime(date, lat, lng)
        fun t(h: Double) = roundMinute(utcMs(date, h))
        return Raw(
            fajr = t(s.hourAngle(-FAJR_ANGLE, false)),
            sunrise = t(s.sunrise),
            dhuhr = t(s.transit) + MIN, // the Karachi method's own +1 minute on Dhuhr (adhan methodAdjustments)
            asr = t(s.afternoon(HANAFI_SHADOW)),
            sunset = t(s.sunset),
            isha = t(s.hourAngle(-ISHA_ANGLE, true))
        )
    }

    /** The five prayer windows for [date] plus the three prohibited times, by the Islamic Foundation rules. */
    fun computeDay(date: LocalDate, lat: Double, lng: Double): DayPrayers {
        val today = raw(date, lat, lng)
        val tomorrow = raw(date.plusDays(1), lat, lng)
        val yesterday = raw(date.minusDays(1), lat, lng)
        val extra = PRECAUTION_MIN * MIN

        val fajr = today.fajr + extra
        val dhuhr = today.dhuhr + extra
        val sunset = today.sunset // with the Karachi method Maghrib starts at sunset exactly
        val maghrib = sunset + extra
        val nextFajr = tomorrow.fajr + extra

        return DayPrayers(
            windows = listOf(
                PrayerWindow(Prayer.Fajr, fajr, today.sunrise),
                PrayerWindow(Prayer.Dhuhr, dhuhr, today.asr),
                PrayerWindow(Prayer.Asr, today.asr, sunset),
                PrayerWindow(Prayer.Maghrib, maghrib, today.isha),
                PrayerWindow(Prayer.Isha, today.isha, nextFajr)
            ),
            prevIshaStart = yesterday.isha,
            prohibited = listOf(
                ProhibitedWindow(
                    "sunrise", "Sunrise", today.sunrise, today.sunrise + AFTER_SUNRISE_MIN * MIN,
                    "The sun is rising. No prayer at all, not even a make-up prayer, until it has fully risen."
                ),
                ProhibitedWindow(
                    "zenith", "Sun at its highest", dhuhr - BEFORE_DHUHR_MIN * MIN, dhuhr,
                    "The sun is at its highest point. No prayer at all until Dhuhr begins."
                ),
                ProhibitedWindow(
                    "sunset", "Sunset", sunset - BEFORE_SUNSET_MIN * MIN, sunset,
                    "The sun is setting. No prayer until it has set. If you have not prayed today\u2019s Asr yet, pray it now."
                )
            )
        )
    }

    // ------------------------------------------------------------------ formatting

    private val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    /** "4:50 AM" */
    fun formatClock(ms: Long): String = Instant.ofEpochMilli(ms).atZone(PrayerZone).format(clock)

    /** "1h 24m", "25m" or "<1m". */
    fun formatDuration(ms: Long): String {
        val total = Math.floorDiv(ms, MIN)
        if (total < 1) return "<1m"
        val h = total / 60
        val m = total % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    fun today(nowMs: Long = System.currentTimeMillis()): LocalDate = Instant.ofEpochMilli(nowMs).atZone(PrayerZone).toLocalDate()
}
