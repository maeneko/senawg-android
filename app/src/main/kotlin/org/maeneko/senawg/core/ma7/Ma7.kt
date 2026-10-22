package org.maeneko.senawg.core.ma7

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.codedMessage
import org.maeneko.senawg.core.sen.KeyDevice
import org.maeneko.senawg.core.sen.KeyDevices

/**
 * MA7's site API, the desktop's main/ma7.ts: «Профиль» by the login a master key's link carries — with the account's
 * access token after a dot in a fresh link, sent as is. The login alone still opens the account; promo codes, payment and
 * reports take the token. Both are kept out of the journal (core/config/Redact.kt).
 */
const val MA7_ORIGIN = "https://amnesia.ma7neko.ru"

/** A failure with a message for the person; the screen shows it as it is. */
class Ma7Error(code: ErrorCode, params: Map<String, String> = emptyMap(), detail: String? = null) : AppError(code, params, detail)

/** Users.status in MA7: 0 not paid, 1 active, 2 payment being checked, 3 payment overdue. */
@Serializable
enum class ProfileStatus { UNPAID, ACTIVE, PROCESSING, OVERDUE }

/** «Профиль»: the MA7 account behind a master key. Amounts in rubles. */
@Serializable
data class Profile(
    val login: String,
    val status: ProfileStatus,
    /** Epoch ms the paid period ends; null before the first payment. */
    val paidUntil: Long?,
    val balance: Double,
    /** What the next month costs, promo codes taken off. */
    val monthly: Double,
    /** Keys the account pays for. */
    val keys: Int,
)

/** What more devices cost now (keyquote): the ones above those already paid for this period are paid for the days left of it. */
data class KeyQuote(
    val current: Int,
    val paid: Int,
    val target: Int,
    val price: Double,
    val addKeys: Int,
    val fullMonthly: Double,
    val discountMonthly: Double,
    val daysLeft: Int,
    val periodDays: Int,
    /** To pay now, off the balance. */
    val amount: Double,
    /** What a month costs from the end date on, with [target] devices. */
    val monthlyNext: Double,
    val balance: Double,
    val shortfall: Double,
    val paidUntil: Long?,
    val maxKeys: Int,
)

data class KeyQuotes(val maxKeys: Int, val quotes: List<KeyQuote>)

sealed interface KeyPurchase {
    data class Done(val devices: Int, val charged: Double, val balance: Double?) : KeyPurchase

    /** MA7 counted another sum than the one shown: nothing was charged, here is the new count. */
    data class Refused(val quote: KeyQuote, val error: String) : KeyPurchase
}

/** Where to send the money for the subscription: a transfer by phone number (СБП). */
data class PaymentDetails(val bank: String, val phone: String, val recipient: String?)

/** What a promo code takes off: rubles or percent, off the whole subscription or off each device. */
data class PromoDiscount(val percent: Boolean, val value: Double, val perDevice: Boolean)

sealed interface PromoResult {
    data class Applied(val discount: PromoDiscount) : PromoResult
    data class Refused(val error: String) : PromoResult
}

/** One entry of the notice center (`getnotices`). */
data class Ma7Notice(
    val id: String,
    /** `announce`, `payment_ok`, `ending`, `overdue`… — only decides whether the notice leads to «Профиль». */
    val kind: String,
    val tone: Tone,
    val priority: Priority,
    val title: String,
    val text: String?,
    val at: Long,
)

enum class Tone { INFO, SUCCESS, WARN, ERROR }
enum class Priority { HIGH, NORMAL, LOW }

/**
 * «Репорт» as MA7 takes it (POST /api/page/report). `server`, `logs`, `systemInfo`: null when it is not about a server,
 * or the person left the journal or the device out — then the field is not sent at all.
 */
data class Ma7Report(val message: String, val server: String?, val logs: String?, val appVersion: String, val systemInfo: String?)

private val STATUSES = ProfileStatus.entries

private fun JsonElement?.num(): Double? {
    val p = this as? JsonPrimitive ?: return null
    if (p.isString) return p.content.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }
    return p.doubleOrNull?.takeIf { it.isFinite() }
}

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonElement?.int(): Int? = num()?.toInt()

/** An ISO date as the API writes it; without a zone it is UTC. */
internal fun parseTime(value: JsonElement?): Long? {
    val s = value.text() ?: return null
    return try {
        Instant.parse(s).toEpochMilli()
    } catch (_: Exception) {
        try {
            OffsetDateTime.parse(s).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                LocalDateTime.parse(s.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }
}

fun parseProfile(login: String, data: JsonElement?): Profile {
    val d = data as? JsonObject ?: JsonObject(emptyMap())
    val status = d["status"].int()
    val balance = d["balance"].num()
    val monthly = d["reqBalance"].num()
    if (status == null || status !in STATUSES.indices || balance == null || monthly == null) throw Ma7Error(ErrorCode.MA7_02)
    return Profile(login, STATUSES[status], parseTime(d["end_time"]), balance, monthly, d["activeKeys"].int() ?: 0)
}

/** applypromo answers with the code itself: discount_type 0 ₽ / 1 %, applies_to 1 whole subscription / 2 each key. */
fun parseDiscount(d: JsonObject) = PromoDiscount(
    percent = d["discount_type"].int() == 1,
    value = d["discount_value"].num() ?: 0.0,
    perDevice = d["applies_to"].int() == 2,
)

/** keyquote (and the `quote` of a refused setkeycount) as MA7 counts it. A sum that cannot be read is refused: the person is about to be charged it. */
fun parseQuote(data: JsonElement?, maxKeys: Int? = null): KeyQuote {
    val d = data as? JsonObject ?: JsonObject(emptyMap())
    fun need(key: String): Double = d[key].num() ?: throw Ma7Error(ErrorCode.MA7_03)
    fun needInt(key: String): Int = need(key).toInt()
    return KeyQuote(
        current = needInt("currentKeys"), paid = needInt("paidKeys"), target = needInt("targetCount"),
        price = need("price"), addKeys = needInt("addKeys"), fullMonthly = need("fullMonthly"), discountMonthly = need("discountMonthly"),
        daysLeft = needInt("daysLeft"), periodDays = needInt("periodDays"), amount = need("amount"), monthlyNext = need("monthlyNext"),
        balance = need("balance"), shortfall = need("shortfall"), paidUntil = parseTime(d["end_time"]),
        maxKeys = d["maxKeys"].int() ?: maxKeys ?: needInt("targetCount"),
    )
}

private const val MAX_NOTICES = 50

/** The server is not trusted blindly: whatever does not fit is dropped, long text is cut. */
fun parseNotices(data: JsonElement?): List<Ma7Notice> {
    val arr = data as? JsonArray ?: return emptyList()
    val out = ArrayList<Ma7Notice>()
    for (raw in arr.take(MAX_NOTICES)) {
        val d = raw as? JsonObject ?: continue
        val id = d["id"].text()
        val title = d["title"].text()
        val at = d["at"].num()?.toLong()
        if (id == null || id.length > 64 || title == null || at == null) continue
        out += Ma7Notice(
            id = id,
            kind = d["kind"].text() ?: "announce",
            tone = when (d["tone"].text()) { "success" -> Tone.SUCCESS; "warn" -> Tone.WARN; "error" -> Tone.ERROR; else -> Tone.INFO },
            priority = when (d["priority"].text()) { "high" -> Priority.HIGH; "low" -> Priority.LOW; else -> Priority.NORMAL },
            title = title.take(120),
            text = d["text"].text()?.take(1000),
            at = at,
        )
    }
    return out
}

/** The answer to one POST: the status, and the JSON when there was one (a route MA7 does not have answers with HTML). */
class Ma7Response(val status: Int, val data: JsonObject?)

/** The HTTPS exchange itself; throws [Ma7Error] MA7-01 «Нет связи с MA7» when none happened. */
fun interface Ma7Transport {
    suspend fun post(path: String, body: JsonObject): Ma7Response
}

class Ma7Client(private val transport: Ma7Transport) {
    private fun said(data: JsonObject?): String? = data?.get("message").text()

    /** MA7 answers a route it does not have with 404 «Маршрут не найден»; a proxy, with HTML. */
    private fun noRoute(status: Int, data: JsonObject?) = status == 404 && (data == null || said(data) == "Маршрут не найден")

    private fun ok(data: JsonObject?) = (data?.get("success") as? JsonPrimitive)?.contentOrNull == "true"

    /** MA7 refusing in its own words (MA7-06), or in ours when it gave none; the status goes to the journal. */
    private fun fail(status: Int, data: JsonObject?): Nothing =
        throw Ma7Error(ErrorCode.MA7_06, mapOf("reason" to (said(data) ?: "MA7 ответил ошибкой — попробуйте позже")), "HTTP $status")

    private suspend fun post(path: String, vararg fields: Pair<String, Any?>): Ma7Response = transport.post(path, buildJsonObject {
        for ((k, v) in fields) when (v) {
            null -> {}
            is Int -> put(k, v)
            is Double -> put(k, v)
            is Long -> put(k, v)
            else -> put(k, v.toString())
        }
    })

    suspend fun profile(login: String): Profile {
        val (status, data) = post("getinfologin", "login" to login).let { it.status to it.data }
        if (status == 404) throw Ma7Error(ErrorCode.MA7_05)
        if (status != 200 || !ok(data)) fail(status, data)
        return parseProfile(login, data!!["data"])
    }

    suspend fun notices(login: String): List<Ma7Notice> {
        val r = post("getnotices", "login" to login)
        // An older MA7 without the notice center has nothing to say; so does a login it no longer knows.
        if (noRoute(r.status, r.data) || r.status == 404) return emptyList()
        if (r.status != 200 || !ok(r.data)) fail(r.status, r.data)
        return parseNotices(r.data!!["notices"])
    }

    suspend fun promo(login: String, code: String): PromoResult {
        val r = post("applypromo", "login" to login, "code" to code)
        if (r.status == 200 && ok(r.data)) return PromoResult.Applied(parseDiscount(r.data!!))
        // A code that does not apply is an answer, not a failure: MA7 says why in so many words.
        if (r.status in 400..499 && said(r.data) != null) return PromoResult.Refused(codedMessage(ErrorCode.MA7_06, mapOf("reason" to said(r.data)!!)))
        fail(r.status, r.data)
    }

    suspend fun payment(login: String): PaymentDetails {
        val r = post("payment", "login" to login)
        if (noRoute(r.status, r.data)) throw Ma7Error(ErrorCode.MA7_07)
        if (r.status != 200 || !ok(r.data)) fail(r.status, r.data)
        val bank = r.data!!["bank"].text()
        val phone = r.data["phone"].text()
        if (bank == null || phone == null) throw Ma7Error(ErrorCode.MA7_04)
        return PaymentDetails(bank, phone, r.data["recipient"].text())
    }

    suspend fun paid(login: String) {
        val r = post("paid", "login" to login)
        if (noRoute(r.status, r.data)) throw Ma7Error(ErrorCode.MA7_07)
        if (r.status != 200 || !ok(r.data)) fail(r.status, r.data)
    }

    suspend fun keyQuote(login: String, count: Int): KeyQuote {
        val r = post("keyquote", "login" to login, "count" to count)
        if (noRoute(r.status, r.data)) throw Ma7Error(ErrorCode.MA7_08)
        // Inactive (403), over the limit (400), no token (401): MA7 says why in so many words.
        if (r.status != 200 || !ok(r.data)) fail(r.status, r.data)
        return parseQuote(r.data)
    }

    /** Without a count MA7 prices every one from the next up to the most, in one answer. */
    suspend fun keyQuotes(login: String): KeyQuotes {
        val r = post("keyquote", "login" to login)
        if (noRoute(r.status, r.data)) throw Ma7Error(ErrorCode.MA7_08)
        if (r.status != 200 || !ok(r.data)) fail(r.status, r.data)
        val quotes = r.data!!["quotes"] as? JsonArray ?: throw Ma7Error(ErrorCode.MA7_03)
        val maxKeys = r.data["maxKeys"].int() ?: throw Ma7Error(ErrorCode.MA7_03)
        return KeyQuotes(maxKeys, quotes.map { parseQuote(it, maxKeys) }.sortedBy { it.target })
    }

    suspend fun buyKeys(login: String, count: Int, amount: Double): KeyPurchase {
        val r = post("setkeycount", "login" to login, "count" to count, "confirm_amount" to amount)
        if (noRoute(r.status, r.data)) throw Ma7Error(ErrorCode.MA7_08)
        val data = r.data
        if (r.status == 200 && ok(data)) {
            return KeyPurchase.Done(data!!["activeKeys"].int() ?: count, data["charged"].num() ?: 0.0, data["balance"].num())
        }
        val reason = data?.get("reason").text()
        // The period moved under the request: the quote it carries was made before it moved, so it is counted again.
        if (reason == "CONFLICT") return KeyPurchase.Refused(keyQuote(login, count), "Подписка только что изменилась — вот новый расчёт")
        if ((reason == "PAYMENT_REQUIRED" || reason == "INSUFFICIENT_FUNDS") && data?.get("quote") != null) {
            val error = if (reason == "PAYMENT_REQUIRED") "Сумма доплаты изменилась — вот новый расчёт" else "На балансе не хватает — вот новый расчёт"
            return KeyPurchase.Refused(parseQuote(data["quote"]), error)
        }
        // The node did not answer after the money went: the slots are paid, a retry gives the devices for free.
        if (r.status == 502 && (data?.get("charged").num() ?: 0.0) > 0) {
            throw Ma7Error(ErrorCode.MA7_09, detail = "HTTP ${r.status}")
        }
        if (r.status == 502) throw Ma7Error(ErrorCode.MA7_10, detail = "HTTP 502")
        fail(r.status, data)
    }

    suspend fun topup(login: String, count: Int, amount: Double) {
        val r = post("topup", "login" to login, "count" to count, "amount" to amount)
        if (noRoute(r.status, r.data)) throw Ma7Error(ErrorCode.MA7_08)
        if (r.status != 200 || !ok(r.data)) fail(r.status, r.data)
    }

    /** The devices bound to the account's master key, as MA7 reads them from the panel: none of them is marked as this one. No master key: nothing bound. */
    suspend fun masterDevices(login: String): KeyDevices {
        val r = post("getmasterkey", "login" to login)
        if (r.status == 404 && r.data?.get("reason").text() == "NO_MASTER") return KeyDevices(0, emptyList())
        if (r.status != 200 || !ok(r.data)) fail(r.status, r.data)
        val list = r.data!!["device_list"] as? JsonArray ?: JsonArray(emptyList())
        return KeyDevices(
            limit = r.data["device_limit"].int() ?: 0,
            devices = list.mapNotNull { item ->
                val d = item as? JsonObject ?: return@mapNotNull null
                val id = d["id"].int() ?: return@mapNotNull null
                KeyDevice(
                    id = id, name = d["name"].text().orEmpty(), platform = d["platform"].text().orEmpty(), version = d["version"].text().orEmpty(),
                    createdAt = d["created_at"].num()?.toLong() ?: 0, lastSeen = d["last_seen"].num()?.toLong(), current = false,
                )
            },
        )
    }

    suspend fun unbindDevice(login: String, deviceId: Int) {
        val r = post("unbinddevice", "login" to login, "device_id" to deviceId)
        if (r.status != 200 || !ok(r.data)) fail(r.status, r.data)
    }

    suspend fun report(login: String, report: Ma7Report) {
        val r = post(
            "report", "login" to login, "message" to report.message, "server" to report.server?.takeIf { it.isNotEmpty() },
            "logs" to report.logs?.takeIf { it.isNotEmpty() }, "app_version" to report.appVersion, "system_info" to report.systemInfo?.takeIf { it.isNotEmpty() },
        )
        if (noRoute(r.status, r.data)) throw Ma7Error(ErrorCode.REP_01)
        // 201 — saved. Too many in an hour (429), no token (401), an empty text (400): MA7 says why in so many words.
        if ((r.status != 201 && r.status != 200) || !ok(r.data)) fail(r.status, r.data)
    }
}
