package org.maeneko.senawg.core.format

import org.maeneko.senawg.core.settings.ByteUnits
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    private val nb = " "

    @Test
    fun bytes() {
        assertEquals("0 Б", formatBytes(0))
        assertEquals("999 Б", formatBytes(999))
        assertEquals("1,5 КБ", formatBytes(1500))
        assertEquals("205 МБ", formatBytes(205_000_000))
        assertEquals("51 ГБ", formatBytes(51_000_000_000))
        assertEquals("1 КиБ", formatBytes(1024, ByteUnits.BINARY))
        assertEquals("—", formatBytes(null))
        assertEquals("1${nb}000 ТБ", formatBytes(1_000_000_000_000_000))
    }

    @Test
    fun plurals() {
        assertEquals("1 запись", pluralEntries(1))
        assertEquals("3 записи", pluralEntries(3))
        assertEquals("5 записей", pluralEntries(5))
        assertEquals("11 записей", pluralEntries(11))
        assertEquals("21 запись", pluralEntries(21))
        assertEquals("2 сайта", pluralSites(2))
    }

    @Test
    fun durations() {
        assertEquals("только что", formatAgo(100, 100_000 + 30_000))
        assertEquals("5 мин назад", formatAgo(100, 100_000 + 5 * 60_000L))
        assertEquals("2 дн назад", formatAgo(0, 2 * 86_400_000L))
    }

    /** The pill counts from the first second; the hours never pad, the minutes and seconds always do. */
    @Test
    fun stopwatch() {
        assertEquals("0:00:00", formatStopwatch(0, 0))
        assertEquals("0:00:00", formatStopwatch(1_000, 0))
        assertEquals("0:00:07", formatStopwatch(0, 7_000))
        assertEquals("0:00:59", formatStopwatch(0, 59_999))
        assertEquals("0:01:00", formatStopwatch(0, 60_000))
        assertEquals("0:12:44", formatStopwatch(0, 12 * 60_000L + 44_000))
        assertEquals("0:59:59", formatStopwatch(0, 59 * 60_000L + 59_000))
        assertEquals("1:00:00", formatStopwatch(0, 3_600_000))
        assertEquals("1:47:14", formatStopwatch(0, 3_600_000L + 47 * 60_000L + 14_000))
        assertEquals("10:00:00", formatStopwatch(0, 36_000_000))
        assertEquals("24:00:00", formatStopwatch(0, 86_400_000))
    }

    /** The same age in words, for the screen reader: no digits to spell out one by one, the plurals kept right. */
    @Test
    fun spokenDurations() {
        assertEquals("меньше минуты", formatUptimeSpoken(0, 59_000))
        assertEquals("1 минута", formatUptimeSpoken(0, 60_000))
        assertEquals("12 минут", formatUptimeSpoken(0, 12 * 60_000L))
        assertEquals("1 час 5 минут", formatUptimeSpoken(0, 65 * 60_000L))
        assertEquals("1 час 47 минут", formatUptimeSpoken(0, 3_600_000L + 47 * 60_000L + 14_000))
        assertEquals("2 часа", formatUptimeSpoken(0, 2 * 3_600_000L))
        assertEquals("1 день", formatUptimeSpoken(0, 24 * 3_600_000L))
        assertEquals("2 дня 3 часа", formatUptimeSpoken(0, (2 * 24 + 3) * 3_600_000L))
        assertEquals("меньше минуты", formatUptimeSpoken(60_000, 0))
    }

    @Test
    fun endpointHosts() {
        assertEquals("203.0.113.7", endpointHost("203.0.113.7:51820"))
        assertEquals("2001:db8::1", endpointHost("[2001:db8::1]:51820"))
        assertEquals("2001:db8::1", endpointHost("2001:db8::1"))
        assertEquals("vpn.example.com", endpointHost("vpn.example.com:443"))
    }

    @Test
    fun rubles() {
        assertEquals("1\u00A0250", formatAmount(1250.0))
        assertEquals("99,5", formatAmount(99.5))
        assertEquals("33,33", formatAmount(33.333))
        assertEquals("0", formatAmount(0.0))
        assertEquals("1\u00A0250\u00A0₽", formatRubles(1250.0))
        assertEquals("3 дня", pluralDays(3))
        assertEquals("21 день", pluralDays(21))
        assertEquals("5 устройств", pluralDevices(5))
        assertEquals("1 устройство", pluralDevices(1))
    }

    @Test
    fun dates() {
        val tz = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        try {
            assertEquals("28 ноября 2026", formatDate(1_795_867_200_000L))
        } finally {
            java.util.TimeZone.setDefault(tz)
        }
    }
}
