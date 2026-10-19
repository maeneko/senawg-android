package org.maeneko.senawg.vpn

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import java.util.Locale
import java.util.TimeZone
import org.maeneko.senawg.mobile.Mobile

private fun gb(bytes: Long) = String.format(Locale("ru"), "%.1f ГБ", bytes / 1073741824.0).replace(".0 ", " ")

private fun duration(sec: Long): String {
    val days = sec / 86_400
    val hours = sec % 86_400 / 3_600
    val minutes = sec % 3_600 / 60
    return when {
        days > 0 -> "$days д $hours ч"
        hours > 0 -> "$hours ч $minutes мин"
        else -> "$minutes мин"
    }
}

private fun cores(n: Int): String = when {
    n % 10 == 1 && n % 100 != 11 -> "ядро"
    n % 10 in 2..4 && n % 100 !in 12..14 -> "ядра"
    else -> "ядер"
}

/**
 * What a «Репорт» says about the phone (Настройки → Диагностика → «Репорт», «Приложить данные об устройстве»): the system and
 * its build, the hardware, the screen, the battery policy and the engine. Nothing that names the person — no account, no
 * device name, no addresses of any kind.
 */
fun describeDevice(context: Context): String {
    val lines = ArrayList<String>()
    lines += "Система: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    lines += "Устройство: ${Build.MANUFACTURER} ${Build.MODEL}".trim()
    if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SECURITY_PATCH.isNotEmpty()) lines += "Обновления безопасности: ${Build.VERSION.SECURITY_PATCH}"
    lines += "Архитектура: ${Build.SUPPORTED_ABIS.joinToString(", ")}"
    val n = Runtime.getRuntime().availableProcessors()
    val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.takeIf { it.isNotEmpty() && it != Build.UNKNOWN } else null
    lines += "Процессор: ${if (soc != null) "$soc, " else ""}$n ${cores(n)}"
    runCatching {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        lines += "Память: ${gb(info.totalMem)}, свободно ${gb(info.availMem)}${if (info.lowMemory) " (системе не хватает памяти)" else ""}"
    }
    runCatching {
        val fs = StatFs(context.filesDir.path)
        lines += "Хранилище: свободно ${gb(fs.availableBytes)} из ${gb(fs.totalBytes)}"
    }
    lines += "Система работает: ${duration(SystemClock.elapsedRealtime() / 1000)}"
    lines += "Язык и часовой пояс: ${Locale.getDefault().toLanguageTag()}, ${TimeZone.getDefault().id}"
    val m = context.resources.displayMetrics
    lines += "Экран: ${m.widthPixels}×${m.heightPixels}, ${m.densityDpi} dpi"
    val power = context.getSystemService(PowerManager::class.java)
    lines += "Экономия заряда: ${if (power.isPowerSaveMode) "включена" else "выключена"}; без ограничений для SenAWG: ${if (power.isIgnoringBatteryOptimizations(context.packageName)) "да" else "нет"}"
    lines += "Движок: ${Mobile.version()}"
    return lines.joinToString("\n")
}
