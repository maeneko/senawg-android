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
        assertEquals("меньше минуты", formatUptime(0, 59_000))
        assertEquals("12 мин", formatUptime(0, 12 * 60_000L))
        assertEquals("1 ч 05 мин", formatUptime(0, 65 * 60_000L))
        assertEquals("2 дн 3 ч", formatUptime(0, (2 * 24 + 3) * 3_600_000L))
        assertEquals("только что", formatAgo(100, 100_000 + 30_000))
        assertEquals("5 мин назад", formatAgo(100, 100_000 + 5 * 60_000L))
        assertEquals("2 дн назад", formatAgo(0, 2 * 86_400_000L))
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
