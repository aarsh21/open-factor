package org.openfactor.app

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

/**
 * What this phone has written to Health Connect: one mark per shared item. It belongs to the phone's own Health Connect
 * store, so it is never part of a backup, and a restored log is compared with it like any other change.
 */
data class ShareLedger(
    val enabled: Boolean = false,
    /** Anything dated earlier than this is shared only if it already was. Null shares everything. */
    val since: LocalDate? = null,
    /** Item ID to the mark of what was written; [PENDING] was sent but never confirmed. */
    val shared: Map<String, String> = emptyMap(),
    /** False until this installation has cleared what an earlier one left behind. */
    val cleared: Boolean = false,
    val recovery: String? = null,
    val protected: Set<String> = emptySet(),
) {
    enum class Delivery { NEW, PENDING, CHANGED, CURRENT, PROTECTED }

    fun delivery(id: String, mark: String?): Delivery = when {
        id !in shared -> Delivery.NEW
        mark == null && id in protected -> Delivery.PROTECTED
        shared[id] == PENDING -> Delivery.PENDING
        shared[id] == mark -> Delivery.CURRENT
        else -> Delivery.CHANGED
    }

    /** Turning sharing on never reaches back by itself; [shareEarlier] does that when asked. */
    fun turnedOn(today: LocalDate) = copy(enabled = true, since = today)
    fun turnedOff() = copy(enabled = false)
    fun shareEarlier() = copy(since = null)

    private enum class RecoveryChange { RELEASE, PROTECT_MISSING, RECONCILE }

    /** Only IDs missing at recovery are protected. Once seen again, ordinary edits and deletions apply. */
    fun recovered(token: String?, present: Set<String>): ShareLedger {
        val transition = when {
            token == null -> RecoveryChange.RELEASE
            token != recovery -> RecoveryChange.PROTECT_MISSING
            else -> RecoveryChange.RECONCILE
        }
        return when (transition) {
            RecoveryChange.RELEASE -> if (recovery == null && protected.isEmpty()) this else copy(recovery = null, protected = emptySet())
            RecoveryChange.PROTECT_MISSING -> copy(recovery = token, protected = shared.keys - present)
            RecoveryChange.RECONCILE -> copy(protected = protected.intersect(shared.keys) - present)
        }
    }

    fun encode(): String = JSONObject().put("enabled", enabled).put("since", since?.toString()).put("cleared", cleared)
        .put("recovery", recovery).put("protected", org.json.JSONArray(protected))
        .put("shared", JSONObject(shared)).toString()

    companion object {
        const val PENDING = ""

        fun decode(text: String): ShareLedger = JSONObject(text).let { json ->
            val marks = json.getJSONObject("shared")
            ShareLedger(json.getBoolean("enabled"), if (json.isNull("since")) null else LocalDate.parse(json.getString("since")),
                marks.keys().asSequence().associateWith(marks::getString), json.getBoolean("cleared"),
                if (json.isNull("recovery")) null else json.getString("recovery"),
                json.optJSONArray("protected")?.let { ids -> (0 until ids.length()).mapTo(mutableSetOf(), ids::getString) }.orEmpty())
        }
    }
}

data class ShareItem<T>(val id: String, val item: T, val mark: String)

/** The records to write and to take back so Health Connect says what this app says. */
data class SharePlan<T>(val write: List<ShareItem<T>>, val remove: List<String>) {
    val isEmpty: Boolean get() = write.isEmpty() && remove.isEmpty()
}

/** One kind of thing that can be shared: [L] is where it is kept and [T] is what becomes one record. */
interface Shareable<L, T> {
    /** Everything that has really happened by [now]; the rest stays here until it has. */
    fun ready(log: L, now: Instant, zone: ZoneId): List<T>
    fun id(item: T): String
    fun date(item: T, zone: ZoneId): LocalDate

    /** Everything Health Connect is told about it. The mark changes when this does, and for no other reason. */
    fun said(item: T): List<Any?>

    /** One item is one record for good: writing it again replaces it, so nothing is ever counted twice. */
    fun recordId(id: String): String
}

fun <T> Shareable<*, T>.mark(item: T): String =
    MessageDigest.getInstance("SHA-256").digest(said(item).joinToString("\u0000").encodeToByteArray())
        .take(9).joinToString("") { "%02x".format(it) }

fun <L, T> Shareable<L, T>.plan(log: L, ledger: ShareLedger, now: Instant, zone: ZoneId): SharePlan<T> {
    if (!ledger.enabled) return SharePlan(emptyList(), emptyList())
    val wanted = ready(log, now, zone).filter {
        id(it) in ledger.shared || ledger.since == null || !date(it, zone).isBefore(ledger.since)
    }
    val kept = wanted.mapTo(HashSet(wanted.size), ::id)
    return SharePlan(
        wanted.mapNotNull { item -> mark(item).let { if (ledger.delivery(id(item), it) == ShareLedger.Delivery.CURRENT) null else ShareItem(id(item), item, it) } },
        ledger.shared.keys.filterNot { it in kept || ledger.delivery(it, null) == ShareLedger.Delivery.PROTECTED },
    )
}

/** Items from before sharing was turned on, offered as one explicit action. */
fun <L, T> Shareable<L, T>.earlier(log: L, ledger: ShareLedger, now: Instant, zone: ZoneId): Int =
    if (ledger.since == null) 0 else ready(log, now, zone).count { date(it, zone).isBefore(ledger.since) && id(it) !in ledger.shared }
