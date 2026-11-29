package org.maeneko.senawg.data

import java.io.File
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.maeneko.senawg.core.sen.Subscription
import org.maeneko.senawg.core.sen.SubscriptionStore

class FileSubscriptionStore(dir: File, log: ((String) -> Unit)? = null) : SubscriptionStore {
    private val subs = JsonFile(
        File(dir, "subscriptions.json"), ListSerializer(Subscription.serializer()),
        what = "ключи", log = log,
    ) { emptyList() }
    private val accounts = JsonFile(File(dir, "accounts.json"), ListSerializer(String.serializer())) { emptyList() }

    @Synchronized
    override fun list(): List<Subscription> = subs.read()

    @Synchronized
    override fun save(sub: Subscription) {
        val all = subs.read()
        subs.write(if (all.any { it.id == sub.id }) all.map { if (it.id == sub.id) sub else it } else all + sub)
    }

    @Synchronized
    override fun delete(id: String) = subs.write(subs.read().filter { it.id != id })

    @Synchronized
    override fun accounts(): List<String> = accounts.read()

    @Synchronized
    override fun saveAccounts(logins: List<String>) = accounts.write(logins.distinct())
}
