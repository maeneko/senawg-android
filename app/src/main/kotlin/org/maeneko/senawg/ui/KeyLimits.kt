package org.maeneko.senawg.ui

import org.maeneko.senawg.core.format.formatBytes
import org.maeneko.senawg.core.format.formatDate
import org.maeneko.senawg.core.format.pluralDays
import org.maeneko.senawg.core.ma7.Tone
import org.maeneko.senawg.core.sen.BlockReason
import org.maeneko.senawg.core.sen.SenLimits
import org.maeneko.senawg.core.sen.SubscriptionStatus
import org.maeneko.senawg.core.settings.ByteUnits

/**
 * What a key's capsule says about the key itself: the plan's end, the traffic, the stop the server put on it. It is not
 * the same as [SubscriptionStatus]: «нет связи» is about the last check, while an ended plan or a spent traffic limit
 * is true whatever the last exchange did.
 */
enum class KeyState { ACTIVE, OFFLINE, EXPIRED, TRAFFIC, BLOCKED, REVOKED }

/** The days left under which the capsule takes the accent tone: a week is the last moment to act. */
const val KEY_DAYS_SOON = 7

private const val DAY_MS = 24 * 60 * 60 * 1000L

/** Whether the plan has ended by its date alone — the server may not have said so yet. */
fun keyExpired(limits: SenLimits?, nowMs: Long): Boolean = limits?.expiresAtMs?.let { it <= nowMs } == true

/**
 * The state of the key: a revoked one first, then the stop the server put on it or the date that passed on its own,
 * then the last check (offline), then «активен».
 */
fun keyState(limits: SenLimits?, status: SubscriptionStatus, nowMs: Long): KeyState = when {
    status == SubscriptionStatus.REVOKED -> KeyState.REVOKED
    limits?.blocked == BlockReason.EXPIRED || keyExpired(limits, nowMs) -> KeyState.EXPIRED
    limits?.blocked == BlockReason.TRAFFIC -> KeyState.TRAFFIC
    limits?.blocked != null -> KeyState.BLOCKED
    status == SubscriptionStatus.OFFLINE -> KeyState.OFFLINE
    else -> KeyState.ACTIVE
}

fun keyStateText(state: KeyState): String = when (state) {
    KeyState.ACTIVE -> "Активен"
    KeyState.OFFLINE -> "Нет связи"
    KeyState.EXPIRED -> "Срок истёк"
    KeyState.TRAFFIC -> "Закончился трафик"
    KeyState.BLOCKED -> "Заблокирован"
    KeyState.REVOKED -> "Отозван"
}

/** The tones of the rest of the screen: green for a working key, red for one that does not work, grey for «нет связи». */
fun keyStateTone(state: KeyState): Tone = when (state) {
    KeyState.ACTIVE -> Tone.SUCCESS
    KeyState.OFFLINE -> Tone.INFO
    KeyState.EXPIRED, KeyState.TRAFFIC, KeyState.BLOCKED, KeyState.REVOKED -> Tone.ERROR
}

/** The sentence behind the capsule for a reader that cannot see it: the reason, and the date the capsule has no room for. */
fun keyStateDetail(limits: SenLimits?, status: SubscriptionStatus, nowMs: Long): String {
    val state = keyState(limits, status, nowMs)
    val reason = when (state) {
        KeyState.ACTIVE -> "Ключ работает"
        KeyState.OFFLINE -> "Сервер ключа не отвечает"
        KeyState.EXPIRED -> "Срок ключа истёк"
        KeyState.TRAFFIC -> "Трафик по ключу закончился"
        KeyState.REVOKED -> "Ключ отозван сервером"
        KeyState.BLOCKED -> when (limits?.blocked) {
            BlockReason.MANUAL -> "Ключ заблокирован в панели"
            BlockReason.API -> "Ключ заблокирован через API"
            else -> "Ключ заблокирован"
        }
    }
    val until = limits?.expiresAtMs ?: return reason
    val date = when {
        state == KeyState.EXPIRED -> "действовал до ${formatDate(until)}"
        state == KeyState.REVOKED -> "действовал до ${formatDate(until)}"
        else -> "действует до ${formatDate(until)}"
    }
    return "$reason, $date"
}

/** Whole days until the plan ends, rounded up so the last part of a day still counts as a day; null when there is no end. */
fun keyDaysLeft(expiresAtMs: Long?, nowMs: Long): Int? = when {
    expiresAtMs == null -> null
    expiresAtMs <= nowMs -> 0
    else -> ((expiresAtMs - nowMs + DAY_MS - 1) / DAY_MS).toInt()
}

/**
 * The second capsule: «осталось 12 дней», «остался 1 день», «без срока». Null once the plan has ended — the state
 * capsule says «срок истёк», and two capsules about the same thing only add noise.
 */
fun keyDaysText(expiresAtMs: Long?, nowMs: Long): String? {
    val days = keyDaysLeft(expiresAtMs, nowMs) ?: return "без срока"
    if (days <= 0) return null
    // «остался 1 день», «остался 21 день», но «осталось 11 дней».
    val verb = if (days % 10 == 1 && days % 100 != 11) "остался" else "осталось"
    return "$verb ${pluralDays(days)}"
}

/** The last week takes the accent tone, as the card of the desktop does. */
fun keyDaysSoon(expiresAtMs: Long?, nowMs: Long): Boolean =
    (keyDaysLeft(expiresAtMs, nowMs) ?: Int.MAX_VALUE) in 1 until KEY_DAYS_SOON

/** The date behind the days capsule for a reader that cannot see it. */
fun keyDaysDetail(expiresAtMs: Long?, nowMs: Long): String {
    val end = expiresAtMs ?: return "Ключ без срока"
    val days = keyDaysLeft(end, nowMs) ?: return "Ключ без срока"
    return if (days <= 0) "Срок ключа истёк ${formatDate(end)}" else "${keyDaysText(end, nowMs)}, до ${formatDate(end)}"
}

/**
 * The traffic line: what is spent of the limit, «без лимита» for a key the server counts nothing for, or «израсходовано
 * неизвестно» while the server names a limit but no figure of what is spent. Null when the server limits nothing at all.
 */
fun keyTrafficText(limits: SenLimits?, units: ByteUnits): String? {
    if (limits == null) return null
    val limit = limits.limitBytes?.takeIf { it > 0 } ?: return "без лимита"
    val used = limits.usedBytes ?: return "израсходовано неизвестно"
    return "${bytes(used, units)} из ${bytes(limit, units)}"
}

/** The figure and its unit are one word on a phone: a line must not end between them. The groups are already unbroken. */
private fun bytes(v: Long, units: ByteUnits) = formatBytes(v, units).replace(' ', '\u00A0')

/** How much of the traffic limit is taken, for the bar; null when there is no limit or no figure of what is spent. */
fun keyTrafficFraction(limits: SenLimits?): Float? {
    val limit = limits?.limitBytes?.takeIf { it > 0 } ?: return null
    val used = limits.usedBytes ?: return null
    return (used.toDouble() / limit).toFloat().coerceIn(0f, 1f)
}

/** The bar is red once the limit is reached, or as soon as the server says the traffic is what stopped the key. */
fun keyTrafficFull(limits: SenLimits?): Boolean =
    limits?.blocked == BlockReason.TRAFFIC || (keyTrafficFraction(limits) ?: 0f) >= 1f
