package com.example.expenses

import com.example.expenses.data.*
import com.example.expenses.parser.*
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import androidx.room.withTransaction
import android.content.Context
import androidx.work.WorkManager
import com.example.expenses.sms.SMS_WORK_TAG
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class ExpenseRepository @Inject constructor(
    private val db: ExpenseDatabase,
    private val dao: ExpenseDao,
    private val parser: MessageParser,
    @ApplicationContext private val context: Context
) {
    val transactions = dao.transactions()
    val reviews = dao.reviews()
    val categories = dao.categories()
    val budgets = dao.budgets()
    val splits = dao.splits()

    suspend fun seedCategories() {
        listOf("Food", "Transport", "Personal", "Shopping", "Bills", "Health", "Other").forEach {
            if (dao.categoryNamed(it) == null) dao.putCategory(Category(name = it))
        }
    }

    suspend fun repairUnknownPayees() = db.withTransaction {
        for (item in dao.transactionsWithUnknownPayee()) {
            val parsed = parser.parse(item.body, item.sender) as? ParseResult.Transaction ?: continue
            val name = parsed.merchant?.takeIf { it.isNotBlank() } ?: continue
            dao.setMerchant(item.transactionId, name)
            dao.setType(item.transactionId, parsed.type)
            findCategory(name, item.body, parsed.type)?.let { dao.setCategory(item.transactionId, it) }
        }
    }

    suspend fun addManual(amount: Long, direction: Direction, merchant: String, categoryId: Long?, note: String) {
        require(amount > 0 && merchant.isNotBlank())
        dao.insertTransaction(ExpenseTransaction(amountPaise = amount, direction = direction.name,
            merchant = merchant.trim(), type = "CASH", date = System.currentTimeMillis(),
            categoryId = categoryId, note = note))
    }

    suspend fun ingest(sender: String, body: String, receivedAt: Long) {
        val rawId = stageMessage(sender, body, receivedAt) ?: return
        processRawMessage(rawId)
    }

    /** Stores accepted SMS content in Room before any background work is scheduled. */
    suspend fun stageMessage(sender: String, body: String, receivedAt: Long): Long? {
        if (!SmsFilter.accept(sender, body)) return null
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(("$sender\u0000$receivedAt\u0000$body").toByteArray())
            .joinToString("") { "%02x".format(it) }
        val id = dao.insertRaw(RawMessage(fingerprint = fingerprint, sender = sender, body = body, receivedAt = receivedAt))
        return id.takeIf { it > 0 }
    }

    suspend fun processRawMessage(rawId: Long) = db.withTransaction {
            val raw = dao.rawById(rawId) ?: return@withTransaction
            if (raw.state != "REVIEW") return@withTransaction
            val sender = raw.sender
            val body = raw.body
            val receivedAt = raw.receivedAt
            when (val parsed = parser.parse(body, sender)) {
                is ParseResult.Ignore -> dao.setRawState(rawId, "DISMISSED", parsed.reason)
                is ParseResult.Review -> dao.setRawState(rawId, "REVIEW", parsed.reason)
                is ParseResult.Transaction -> {
                    val ref = parsed.reference
                    val existing = if (ref != null) dao.byReference(ref, parsed.amountPaise, parsed.direction.name) else null
                    if (existing != null) {
                        dao.setRawState(rawId, "DUPLICATE", "Matching reference")
                    } else {
                        val merchant = parsed.merchant ?: "Unknown merchant"
                        val zone = ZoneId.systemDefault()
                        val date = parsed.date?.let {
                            it.atTime(Instant.ofEpochMilli(receivedAt).atZone(zone).toLocalTime())
                                .atZone(zone).toInstant().toEpochMilli()
                        } ?: receivedAt
                        val near = if (ref == null) dao.possibleDuplicate(parsed.amountPaise, parsed.direction.name,
                            date - 120000, date + 120000, merchant) else null
                        if (near != null) {
                            dao.setRawState(rawId, "REVIEW", "Possible duplicate")
                        } else {
                            val category = findCategory(merchant, body, parsed.type)
                            val accountId = parsed.accountLastDigits?.let { digits ->
                                dao.accountNamed(sender, digits)?.id ?: dao.insertAccount(Account(name = sender, lastDigits = digits))
                            }
                            val excluded = Regex("""(?i)credit card (?:bill|payment)|(?:own|self) account|payment received.*card|(?:transfer|funds?)\s+(?:between|to\s+own)|(?:own|self)\s+(?:account|transfer)|account\s+transfer""").containsMatchIn(body)
                            dao.insertTransaction(ExpenseTransaction(amountPaise = parsed.amountPaise,
                                direction = parsed.direction.name, merchant = merchant, type = parsed.type, date = date,
                                sourceId = rawId, categoryId = category, reference = ref, excludedFromSpending = excluded,
                                accountId = accountId, balancePaise = parsed.balancePaise))
                            dao.setRawState(rawId, "PARSED", null)
                        }
                    }
                }
            }
    }

    private suspend fun findCategory(merchant: String, body: String = "", paymentType: String = ""): Long? {
        val normalized = merchant.trim().replace(Regex("""\s+"""), " ").lowercase()
        dao.rule(normalized)?.let { return it.categoryId }
        val name = suggestedCategoryName(merchant, body, paymentType) ?: return null
        return dao.categoryNamed(name)?.id
    }

    suspend fun categorize(tx: ExpenseTransaction, categoryId: Long, applyToMerchant: Boolean) {
        dao.setCategory(tx.id, categoryId)
        if (applyToMerchant) {
            dao.putRule(MerchantRule(merchant = tx.merchant.trim().replace(Regex("""\s+"""), " ").lowercase(),
                categoryId = categoryId, userChosen = true))
            dao.setMerchantCategory(tx.merchant, categoryId)
        }
    }

    suspend fun split(tx: ExpenseTransaction, parts: List<Pair<Long, Long>>) {
        require(parts.size >= 2 && parts.all { it.second > 0 } && parts.sumOf { it.second } == tx.amountPaise)
        db.withTransaction {
            dao.deleteSplits(tx.id)
            dao.insertSplits(parts.map { TransactionSplit(transactionId = tx.id, categoryId = it.first, amountPaise = it.second) })
        }
    }

    suspend fun budget(categoryId: Long, limit: Long) {
        require(limit > 0)
        dao.putBudget(Budget(categoryId = categoryId, limitPaise = limit))
    }
    suspend fun note(id: Long, note: String) = dao.setNote(id, note)
    suspend fun merchant(id: Long, name: String) {
        require(name.isNotBlank())
        dao.setMerchant(id, name.trim())
    }
    suspend fun exclude(id: Long, excluded: Boolean) = dao.setExcluded(id, excluded)
    suspend fun dismiss(id: Long) = dao.setRawState(id, "DISMISSED", "Dismissed by user")
    suspend fun resolve(id: Long, amount: Long, direction: Direction, merchant: String) {
        require(amount > 0 && merchant.isNotBlank())
        db.withTransaction {
            val raw = dao.rawById(id) ?: return@withTransaction
            if (raw.state != "REVIEW") return@withTransaction
            val paymentType = if (Regex("""\bupi\b""", RegexOption.IGNORE_CASE).containsMatchIn(raw.body)) "UPI" else "BANK"
            dao.insertTransaction(ExpenseTransaction(amountPaise = amount, direction = direction.name,
                merchant = merchant.trim(), type = paymentType, date = raw.receivedAt, sourceId = id,
                categoryId = findCategory(merchant, raw.body, paymentType)))
            dao.setRawState(id, "PARSED", "Reviewed by user")
        }
    }
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        val work = WorkManager.getInstance(context)
        work.cancelAllWorkByTag(SMS_WORK_TAG).result.get()
        dao.clearAll()
        work.pruneWork().result.get()
    }
}
