package org.maeneko.senawg.core.format

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import org.maeneko.senawg.core.settings.ByteUnits

private val DECIMAL = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
private val BINARY = listOf("Б", "КиБ", "МиБ", "ГиБ", "ТиБ")

private fun number(v: Double): String {
    val symbols = DecimalFormatSymbols(Locale.ROOT).apply { decimalSeparator = ','; groupingSeparator = ' ' }
    return DecimalFormat("#,##0.#", symbols).format(v)
}

fun formatBytes(bytes: Long?, units: ByteUnits = ByteUnits.DECIMAL): String {
    if (bytes == null) return "—"
    val base = if (units == ByteUnits.DECIMAL) 1000.0 else 1024.0
    val names = if (units == ByteUnits.DECIMAL) DECIMAL else BINARY
    var value = bytes.toDouble()
    var unit = 0
    while (value >= base && unit < names.size - 1) {
        value /= base
        unit++
    }
    return "${number(if (unit == 0) value else Math.round(value * 10) / 10.0)} ${names[unit]}"
}

/** Russian plural: 1 туннель, 2–4 туннеля, 5+ туннелей (11–14 are always «many»). */
fun plural(n: Int, one: String, few: String, many: String): String {
    val mod100 = n % 100
    val mod10 = n % 10
    return when {
        mod100 in 11..14 -> "$n $many"
        mod10 == 1 -> "$n $one"
        mod10 in 2..4 -> "$n $few"
        else -> "$n $many"
    }
}

fun pluralEntries(n: Int) = plural(n, "запись", "записи", "записей")
fun pluralSites(n: Int) = plural(n, "сайт", "сайта", "сайтов")
fun pluralDays(n: Int) = plural(n, "день", "дня", "дней")
fun pluralDevices(n: Int) = plural(n, "устройство", "устройства", "устройств")

/** «1 250», «99,5»: the sum without its sign, for a caller that writes «₽» itself. The group separator does not break a line. */
fun formatAmount(amount: Double): String {
    val symbols = DecimalFormatSymbols(Locale.ROOT).apply { decimalSeparator = ','; groupingSeparator = '\u00A0' }
    return DecimalFormat("#,##0.##", symbols).format(amount)
}

/** «1 250 ₽», «99,5 ₽». */
fun formatRubles(amount: Double) = "${formatAmount(amount)}\u00A0₽"

/** «28 октября 2026». */
fun formatDate(ms: Long): String = java.text.SimpleDateFormat("d MMMM yyyy", Locale("ru")).format(java.util.Date(ms))

/**
 * A running stopwatch, as the pill under the ring shows it: «0:00:07», «0:12:44», «1:47:14», «10:00:00».
 * The hours are unpadded, the minutes and seconds always two digits, so the digits hold still as it counts.
 * A clock that has not started (or a moment in the future) reads «0:00:00».
 */
fun formatStopwatch(sinceMs: Long, nowMs: Long): String {
    val total = maxOf(0L, (nowMs - sinceMs) / 1000)
    val minutes = (total % 3_600) / 60
    val seconds = total % 60
    return "${total / 3_600}:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
}

/**
 * The same age as words, for a screen reader: «меньше минуты», «12 минут», «1 час 47 минут», «2 дня 3 часа».
 * The digits of [formatStopwatch] would be read one by one, so the pills say this instead.
 */
fun formatUptimeSpoken(sinceMs: Long, nowMs: Long): String {
    val minutes = maxOf(0L, (nowMs - sinceMs) / 60_000)
    if (minutes < 1) return "меньше минуты"
    if (minutes < 60) return plural(minutes.toInt(), "минута", "минуты", "минут")
    val hours = minutes / 60
    val rest = (minutes % 60).toInt()
    if (hours < 24) return listOfNotNull(
        plural(hours.toInt(), "час", "часа", "часов"),
        rest.takeIf { it > 0 }?.let { plural(it, "минута", "минуты", "минут") },
    ).joinToString(" ")
    return listOfNotNull(
        plural((hours / 24).toInt(), "день", "дня", "дней"),
        (hours % 24).toInt().takeIf { it > 0 }?.let { plural(it, "час", "часа", "часов") },
    ).joinToString(" ")
}

/** «только что», «5 мин назад», «3 ч назад», «2 дн назад»: how long ago a unix-seconds moment was. */
fun formatAgo(seconds: Long, nowMs: Long): String {
    val minutes = maxOf(0L, (nowMs - seconds * 1000) / 60_000)
    if (minutes < 1) return "только что"
    if (minutes < 60) return "$minutes мин назад"
    val hours = minutes / 60
    if (hours < 24) return "$hours ч назад"
    return "${hours / 24} дн назад"
}

/** Host part of an endpoint, without the port. */
fun endpointHost(endpoint: String): String {
    Regex("^\\[([^\\]]+)\\](?::\\d+)?$").matchEntire(endpoint)?.let { return it.groupValues[1] }
    val colon = endpoint.lastIndexOf(':')
    // More than one colon without brackets: a bare IPv6 address with no port to strip.
    return if (colon > 0 && endpoint.indexOf(':') == colon) endpoint.substring(0, colon) else endpoint
}
