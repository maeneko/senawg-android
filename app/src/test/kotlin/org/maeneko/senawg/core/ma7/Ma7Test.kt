package org.maeneko.senawg.core.ma7

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.maeneko.senawg.core.log.LogEntry
import org.maeneko.senawg.core.log.LogLevel
import org.maeneko.senawg.core.log.LogSource

@OptIn(ExperimentalCoroutinesApi::class)
class Ma7Test {
    private class Fake : Ma7Transport {
        val sent = ArrayList<Pair<String, JsonObject>>()
        val answers = HashMap<String, Ma7Response>()
        fun on(path: String, status: Int, json: String?) { answers[path] = Ma7Response(status, json?.let { Json.parseToJsonElement(it).jsonObject }) }
        override suspend fun post(path: String, body: JsonObject): Ma7Response {
            sent += path to body
            return answers[path] ?: Ma7Response(404, null)
        }
    }

    private class MemStore : Ma7Store {
        var saved = Ma7Saved()
        override fun read() = saved
        override fun write(saved: Ma7Saved) { this.saved = saved }
    }

    private val login = "ma7_3f9a1c.TOKEN"
    private val profileJson = """{"success":true,"data":{"status":1,"balance":"120.5","reqBalance":300,"end_time":"2026-11-28T12:00:00.000Z","activeKeys":3}}"""

    @Test fun profileIsParsed() = runTest {
        val t = Fake().apply { on("getinfologin", 200, profileJson) }
        val p = Ma7Client(t).profile(login)
        assertEquals(ProfileStatus.ACTIVE, p.status)
        assertEquals(120.5, p.balance, 0.0)
        assertEquals(300.0, p.monthly, 0.0)
        assertEquals(3, p.keys)
        assertEquals(1_795_867_200_000L, p.paidUntil)
        assertEquals(login, t.sent.single().second["login"]!!.toString().trim('"'))
    }

    @Test fun anUnknownAccountAndAMuddledAnswerAreSaidSo() = runTest {
        val t = Fake().apply { on("getinfologin", 404, """{"success":false}""") }
        try { Ma7Client(t).profile(login); fail() } catch (e: Ma7Error) { assertEquals("MA7 не нашёл этот аккаунт", e.message) }
        t.on("getinfologin", 200, """{"success":true,"data":{"status":9,"balance":1,"reqBalance":1}}""")
        try { Ma7Client(t).profile(login); fail() } catch (e: Ma7Error) { assertEquals("MA7 прислал непонятный ответ", e.message) }
    }

    @Test fun promoRefusedIsAnAnswerNotAFailure() = runTest {
        val t = Fake().apply { on("applypromo", 400, """{"success":false,"message":"Промокод не найден"}""") }
        assertEquals(PromoResult.Refused("Промокод не найден"), Ma7Client(t).promo(login, "X"))
        t.on("applypromo", 200, """{"success":true,"discount_type":1,"discount_value":10,"applies_to":2}""")
        assertEquals(PromoResult.Applied(PromoDiscount(true, 10.0, true)), Ma7Client(t).promo(login, "X"))
    }

    @Test fun anOldMa7WithoutARouteSaysSoInWords() = runTest {
        val t = Fake().apply { on("payment", 404, """{"message":"Маршрут не найден"}""") }
        try { Ma7Client(t).payment(login); fail() } catch (e: Ma7Error) { assertTrue(e.message!!.startsWith("Оплата из приложения пока недоступна")) }
        assertEquals(emptyList<Ma7Notice>(), Ma7Client(t).notices(login))
    }

    private val quote = """{"currentKeys":3,"paidKeys":3,"targetCount":4,"price":100,"addKeys":1,"fullMonthly":100,"discountMonthly":0,
        "daysLeft":10,"periodDays":30,"amount":33.33,"monthlyNext":400,"balance":10,"shortfall":23.33,"end_time":"2026-11-28T12:00:00Z","maxKeys":8}"""

    @Test fun buyingKeysRefusedCarriesTheNewQuote() = runTest {
        val t = Fake().apply { on("setkeycount", 402, """{"success":false,"reason":"INSUFFICIENT_FUNDS","quote":$quote}""") }
        val r = Ma7Client(t).buyKeys(login, 4, 33.33)
        assertTrue(r is KeyPurchase.Refused)
        r as KeyPurchase.Refused
        assertEquals(4, r.quote.target)
        assertEquals("На балансе не хватает — вот новый расчёт", r.error)
    }

    @Test fun buyingKeysThatWentThroughSaysHowManyAndWhatWasCharged() = runTest {
        val t = Fake().apply { on("setkeycount", 200, """{"success":true,"activeKeys":4,"charged":33.33,"balance":76.67}""") }
        assertEquals(KeyPurchase.Done(4, 33.33, 76.67), Ma7Client(t).buyKeys(login, 4, 33.33))
    }

    @Test fun aKeyNodeThatFailedAfterTheMoneyWentIsToldApart() = runTest {
        val t = Fake().apply { on("setkeycount", 502, """{"success":false,"charged":50}""") }
        try { Ma7Client(t).buyKeys(login, 4, 50.0); fail() } catch (e: Ma7Error) { assertTrue(e.message!!.startsWith("Доплата прошла")) }
        t.on("setkeycount", 502, """{"success":false}""")
        try { Ma7Client(t).buyKeys(login, 4, 50.0); fail() } catch (e: Ma7Error) { assertTrue(e.message!!.contains("деньги не списаны")) }
    }

    @Test fun quotesAreSortedAndTheMostIsKnown() = runTest {
        val t = Fake().apply { on("keyquote", 200, """{"success":true,"maxKeys":8,"quotes":[$quote,${quote.replace("\"targetCount\":4", "\"targetCount\":2")}]}""") }
        val q = Ma7Client(t).keyQuotes(login)
        assertEquals(listOf(2, 4), q.quotes.map { it.target })
        assertEquals(8, q.maxKeys)
    }

    @Test fun aQuoteThatCannotBeReadIsRefused() {
        try { parseQuote(Json.parseToJsonElement("""{"currentKeys":1}""")); fail() } catch (e: Ma7Error) { assertEquals("MA7 прислал непонятный расчёт", e.message) }
    }

    @Test fun noticesThatDoNotFitAreDropped() {
        val list = parseNotices(Json.parseToJsonElement("""[
            {"id":"a","kind":"ending","tone":"warn","priority":"high","title":"Скоро конец","at":5},
            {"id":"b","title":"нет времени"},
            {"id":"","title":"x","at":1},
            {"id":"c","tone":"weird","title":"T","text":"body","at":7}]"""))
        assertEquals(listOf("a", "c"), list.map { it.id })
        assertEquals(Tone.WARN, list[0].tone)
        assertEquals(Priority.HIGH, list[0].priority)
        assertEquals(Tone.INFO, list[1].tone)
        assertEquals("announce", list[1].kind)
    }

    @Test fun noticesOfTheSubscriptionLeadToTheProfile() {
        val n = Ma7Notice("1", "overdue", Tone.ERROR, Priority.HIGH, "Просрочено", null, 1)
        val m = Ma7Notice("2", "announce", Tone.INFO, Priority.NORMAL, "Новость", null, 2)
        val out = toAppNotices(mapOf("a" to listOf(n, m)))
        assertEquals(AppView.PROFILE, out[0].action!!.view)
        assertNull(out[1].action)
        assertEquals("ma7-a-1", out[0].id)
    }

    @Test fun closedNoticesMa7NoLongerSendsAreForgotten() {
        val fresh = listOf(Ma7Notice("1", "x", Tone.INFO, Priority.LOW, "t", null, 1))
        assertEquals(listOf("ma7-a-2"), forgotten(listOf("ma7-a-1", "ma7-a-2", "ma7-b-9", "sen-revoked-1"), "a", fresh))
    }

    @Test fun noticeIdsNeverCarryTheToken() {
        val n = Ma7Notice("1", "x", Tone.INFO, Priority.LOW, "t", null, 1)
        val id = toAppNotices(mapOf("ma7_abc123.SECRETTOKEN" to listOf(n)))[0].id
        assertEquals("ma7-ma7_abc123-1", id)
        assertEquals(listOf("ma7-ma7_abc123-2"), forgotten(listOf(id, "ma7-ma7_abc123-2"), "ma7_abc123.SECRETTOKEN", listOf(n)))
    }

    private fun profile(status: ProfileStatus, balance: Double = 100.0, until: Long? = 1000) = Profile(login, status, until, balance, 300.0, 3)

    @Test fun anApprovedPaymentIsSeenByTheMoneyOrTheDate() {
        val before = Baseline(100.0, 1000)
        assertNull(paymentOutcome(before, profile(ProfileStatus.PROCESSING)))
        assertEquals(PaymentOutcome.APPROVED, paymentOutcome(before, profile(ProfileStatus.ACTIVE, 400.0)))
        assertEquals(PaymentOutcome.APPROVED, paymentOutcome(before, profile(ProfileStatus.ACTIVE, 100.0, 5000)))
        assertEquals(PaymentOutcome.REJECTED, paymentOutcome(before, profile(ProfileStatus.UNPAID)))
    }

    @Test fun aPaymentRequestIsTrackedUntilTheAdminAnswers() = runTest {
        val store = MemStore()
        var clock = 10_000L
        val accounts = Ma7Accounts(Ma7Client(Fake()), store, TestScope(), { clock })
        // A request sent from the bot shows up as processing: that account is the baseline.
        assertNull(accounts.trackPayment(profile(ProfileStatus.PROCESSING)))
        assertNotNull(accounts.pendingPayment(login))
        assertEquals(PaymentOutcome.REJECTED, accounts.trackPayment(profile(ProfileStatus.ACTIVE)))
        assertTrue(accounts.paymentRejected(login))
        assertNull(accounts.pendingPayment(login))
        clock += 4 * 86_400_000L
        assertFalse(accounts.paymentRejected(login))
    }

    @Test fun anApprovedPaymentClearsTheRequest() = runTest {
        val accounts = Ma7Accounts(Ma7Client(Fake()), MemStore(), TestScope())
        accounts.startPayment(profile(ProfileStatus.ACTIVE, 100.0))
        assertEquals(PaymentOutcome.APPROVED, accounts.trackPayment(profile(ProfileStatus.ACTIVE, 400.0)))
        assertNull(accounts.pendingPayment(login))
        assertFalse(accounts.paymentRejected(login))
    }

    @Test fun dismissingARejectionRemovesIt() = runTest {
        val accounts = Ma7Accounts(Ma7Client(Fake()), MemStore(), TestScope())
        accounts.startPayment(profile(ProfileStatus.ACTIVE))
        accounts.trackPayment(profile(ProfileStatus.UNPAID))
        assertTrue(accounts.paymentRejected(login))
        accounts.dismissRejection(login)
        assertFalse(accounts.paymentRejected(login))
    }

    @Test fun theReportHasOnlyWhatWasAskedFor() {
        val now = 10_000_000L
        val entries = listOf(
            LogEntry(1, now - 40 * 60_000, LogLevel.INFO, LogSource.APP, "давно"),
            LogEntry(2, now - 5 * 60_000, LogLevel.WARN, LogSource.APP, "недавно"),
        )
        fun build(logs: Boolean, device: Boolean, tunnel: Boolean = true) = buildReport(
            ReportSource("не работает", if (tunnel) ReportTunnel("Германия", "203.0.113.7:51820") else null, entries, now, "0.1.0", "Система: Android 16", logs, device),
        )
        val full = build(logs = true, device = true)
        assertEquals("Германия (203.0.113.7)", full.report.server)
        assertEquals(1, full.logEntries)
        assertTrue(full.report.logs!!.endsWith("недавно"))
        assertFalse(full.report.logs!!.contains("давно\n") || full.report.logs!!.contains("давно "))
        assertEquals("Система: Android 16", full.report.systemInfo)
        val bare = build(logs = false, device = false, tunnel = false)
        assertNull(bare.report.logs)
        assertNull(bare.report.systemInfo)
        assertNull(bare.report.server)
    }

    @Test fun theReportFieldsAreSentOnlyWhenPresent() = runTest {
        val t = Fake().apply { on("report", 201, """{"success":true}""") }
        Ma7Client(t).report(login, Ma7Report("текст", null, null, "0.1.0", null))
        val body = t.sent.single().second
        assertEquals(setOf("login", "message", "app_version"), body.keys)
    }
}
