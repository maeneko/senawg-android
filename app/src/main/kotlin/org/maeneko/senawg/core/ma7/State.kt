package org.maeneko.senawg.core.ma7

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.serialization.Serializable

/** The last answer MA7 gave for a login, so «Профиль» opens on it instead of on an empty card. [at]: epoch ms of the answer. */
@Serializable
data class CachedProfile(val profile: Profile, val at: Long)

/**
 * The payment request this device knows about, per login: waiting for the admin ([pending], with the account as it was), or
 * turned down ([rejectedAt], until «Оплатить снова» / «Написать в бот», or [REJECTION_DAYS]). Kept across restarts: the admin
 * may answer while the application is closed, and the red card must still be there when it opens.
 */
@Serializable
data class PaymentEntry(
    val pending: Boolean = false,
    val balance: Double = 0.0,
    val paidUntil: Long? = null,
    val rejectedAt: Long? = null,
)

@Serializable
data class Ma7Saved(val profiles: Map<String, CachedProfile> = emptyMap(), val payments: Map<String, PaymentEntry> = emptyMap())

interface Ma7Store {
    fun read(): Ma7Saved
    fun write(saved: Ma7Saved)
}

/** What the account looked like while the admin checked the transfer: the answer is read against it. */
data class Baseline(val balance: Double, val paidUntil: Long?)

enum class PaymentOutcome { APPROVED, REJECTED }

/** How long a turned-down payment keeps its red card when nothing is done about it. */
const val REJECTION_DAYS = 3

/**
 * The admin's answer as MA7 shows it in the account. Taking a payment puts the money on the balance (a renewal: the scheduler
 * charges it when the period ends) or, the first time, sets the period; turning it down puts the status back and changes
 * neither. Still `processing` — no answer yet.
 */
fun paymentOutcome(before: Baseline, now: Profile): PaymentOutcome? {
    if (now.status == ProfileStatus.PROCESSING) return null
    val grew = now.balance > before.balance || (now.paidUntil ?: 0) > (before.paidUntil ?: 0)
    return if (grew) PaymentOutcome.APPROVED else PaymentOutcome.REJECTED
}

/** The profile cache and the payment requests, over a [Ma7Store]. */
class Ma7Accounts(private val client: Ma7Client, private val store: Ma7Store, private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    private val inFlight = ConcurrentHashMap<String, Deferred<CachedProfile>>()
    private val lock = Any()

    fun cached(login: String): CachedProfile? = store.read().profiles[login]

    /** Asks MA7 for the account and remembers the answer; one request per login at a time. */
    suspend fun load(login: String): CachedProfile {
        val request = inFlight.computeIfAbsent(login) {
            scope.async {
                try {
                    val entry = CachedProfile(client.profile(login), now())
                    synchronized(lock) { store.read().let { store.write(it.copy(profiles = it.profiles + (login to entry))) } }
                    entry
                } finally {
                    inFlight.remove(login)
                }
            }
        }
        return request.await()
    }

    /** Keeps only the logins still named by a master key, and fetches the accounts not seen yet in the background. */
    fun sync(logins: List<String>) {
        synchronized(lock) {
            val saved = store.read()
            val kept = saved.profiles.filterKeys { it in logins }
            val paid = saved.payments.filterKeys { it in logins }
            if (kept.size != saved.profiles.size || paid.size != saved.payments.size) store.write(saved.copy(profiles = kept, payments = paid))
        }
        for (login in logins) if (cached(login) == null) scope.async { runCatching { load(login) } }
    }

    private fun update(login: String, entry: PaymentEntry?) = synchronized(lock) {
        val saved = store.read()
        store.write(saved.copy(payments = if (entry == null) saved.payments - login else saved.payments + (login to entry)))
    }

    private fun entry(login: String) = store.read().payments[login]

    /** «Подтвердить» went through: the account as it was before is what the answer is read against. */
    fun startPayment(profile: Profile) = update(profile.login, PaymentEntry(pending = true, balance = profile.balance, paidUntil = profile.paidUntil))

    /**
     * Every fresh answer about the account goes through here. A request sent from the bot shows up as `processing` the first time,
     * and the account as it is then is the baseline. The answer, once it comes, is returned; a rejection stays remembered.
     */
    fun trackPayment(profile: Profile): PaymentOutcome? {
        val e = entry(profile.login)
        if (profile.status == ProfileStatus.PROCESSING) {
            if (e == null || !e.pending) startPayment(profile)
            return null
        }
        if (e == null || !e.pending) return null
        val outcome = paymentOutcome(Baseline(e.balance, e.paidUntil), profile)
        update(profile.login, if (outcome == PaymentOutcome.REJECTED) PaymentEntry(rejectedAt = now()) else null)
        return outcome
    }

    fun paymentRejected(login: String): Boolean {
        val at = entry(login)?.rejectedAt ?: return false
        return now() - at < REJECTION_DAYS * 86_400_000L
    }

    /** The account as it was when the request went to the admin; null when none is waiting. */
    fun pendingPayment(login: String): Baseline? = entry(login)?.takeIf { it.pending }?.let { Baseline(it.balance, it.paidUntil) }

    /** «Оплатить снова» or «Написать в бот»: the red card goes. */
    fun dismissRejection(login: String) {
        if (paymentRejected(login)) update(login, null)
    }
}
