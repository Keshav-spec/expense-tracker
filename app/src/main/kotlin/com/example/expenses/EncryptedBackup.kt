package com.example.expenses

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.expenses.data.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/** Password-encrypted, portable backup of every Room table. The password is never persisted. */
@Singleton
class EncryptedBackup @Inject constructor(
    private val db: ExpenseDatabase,
    private val dao: ExpenseDao,
    @param:ApplicationContext private val context: Context
) {
    suspend fun exportTo(uri: Uri, password: CharArray) = withContext(Dispatchers.IO) {
        try {
            require(password.size >= MIN_PASSWORD_LENGTH) { "Use a password with at least $MIN_PASSWORD_LENGTH characters." }
            val plain = snapshotJson().toByteArray(Charsets.UTF_8)
            val encrypted = encryptBackup(plain, password)
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(encrypted) }
                ?: error("Could not open the selected file for writing.")
        } finally {
            password.fill('\u0000')
        }
    }

    suspend fun restoreFrom(uri: Uri, password: CharArray) = withContext(Dispatchers.IO) {
        try {
            require(password.size >= MIN_PASSWORD_LENGTH) { "Enter the password used to create this backup." }
            val encrypted = context.contentResolver.openInputStream(uri)?.use { it.readLimited(MAX_BACKUP_BYTES) }
                ?: error("Could not open the selected backup.")
            val plain = decryptBackup(encrypted, password)
            val root = try { JSONObject(String(plain, Charsets.UTF_8)) } finally { plain.fill(0) }
            require(root.getInt("backupVersion") == BACKUP_VERSION) { "This backup version is not supported." }
            val tables = root.getJSONObject("tables")
            val raw = tables.array("rawMessages") { rawMessage() }
            val accounts = tables.array("accounts") { account() }
            val categories = tables.array("categories") { category() }
            val rules = tables.array("merchantRules") { merchantRule() }
            val transactions = tables.array("transactions") { transaction() }
            val budgets = tables.array("budgets") { budget() }
            val splits = tables.array("transactionSplits") { transactionSplit() }
            validate(raw, accounts, categories, rules, transactions, budgets, splits)

            // Parse and validate the complete file before opening the replacement transaction.
            db.withTransaction {
                dao.clearAll()
                if (raw.isNotEmpty()) dao.restoreRawMessages(raw)
                if (accounts.isNotEmpty()) dao.restoreAccounts(accounts)
                if (categories.isNotEmpty()) dao.restoreCategories(categories)
                if (rules.isNotEmpty()) dao.restoreMerchantRules(rules)
                if (transactions.isNotEmpty()) dao.restoreTransactions(transactions)
                if (budgets.isNotEmpty()) dao.restoreBudgets(budgets)
                if (splits.isNotEmpty()) dao.restoreSplits(splits)
            }
        } finally {
            password.fill('\u0000')
        }
    }

    private suspend fun snapshotJson(): String = db.withTransaction {
        val tables = JSONObject()
            .put("rawMessages", dao.allRawMessages().json { it.json() })
            .put("accounts", dao.allAccounts().json { it.json() })
            .put("categories", dao.allCategories().json { it.json() })
            .put("merchantRules", dao.allMerchantRules().json { it.json() })
            .put("transactions", dao.allTransactions().json { it.json() })
            .put("budgets", dao.allBudgets().json { it.json() })
            .put("transactionSplits", dao.allSplits().json { it.json() })
        JSONObject().put("backupVersion", BACKUP_VERSION).put("tables", tables).toString()
    }

    private fun encryptBackup(plain: ByteArray, password: CharArray): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val iv = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
        val key = try { deriveKey(password, salt) } catch (error: Exception) {
            salt.fill(0); plain.fill(0); throw error
        }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            ByteArrayOutputStream(MAGIC.size + salt.size + iv.size + plain.size + 16).use { out ->
                out.write(MAGIC); out.write(salt); out.write(iv); out.write(cipher.doFinal(plain)); out.toByteArray()
            }
        } finally {
            key.fill(0)
            salt.fill(0)
            plain.fill(0)
        }
    }

    private fun decryptBackup(file: ByteArray, password: CharArray): ByteArray {
        require(file.size in (MAGIC.size + SALT_BYTES + IV_BYTES + 16)..MAX_BACKUP_BYTES) { "Backup file is invalid or too large." }
        require(file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "This is not an Expense Tracker backup." }
        val saltStart = MAGIC.size
        val ivStart = saltStart + SALT_BYTES
        val ciphertextStart = ivStart + IV_BYTES
        val salt = file.copyOfRange(saltStart, ivStart)
        val key = try { deriveKey(password, salt) } finally { salt.fill(0) }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, file.copyOfRange(ivStart, ciphertextStart)))
            cipher.doFinal(file, ciphertextStart, file.size - ciphertextStart)
        } finally {
            key.fill(0)
            file.fill(0)
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_BITS)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun validate(
        raw: List<RawMessage>, accounts: List<Account>, categories: List<Category>, rules: List<MerchantRule>,
        transactions: List<ExpenseTransaction>, budgets: List<Budget>, splits: List<TransactionSplit>
    ) {
        val all = raw.size + accounts.size + categories.size + rules.size + transactions.size + budgets.size + splits.size
        require(all <= MAX_ROWS) { "Backup contains too many records." }
        require((raw.map { it.id } + accounts.map { it.id } + categories.map { it.id } + rules.map { it.id } +
            transactions.map { it.id } + budgets.map { it.id } + splits.map { it.id }).all { it > 0 }) { "Backup contains an invalid record ID." }
        require(transactions.all { it.amountPaise > 0 && it.direction in setOf("DEBIT", "CREDIT") }) { "Backup contains an invalid transaction." }
        require(budgets.all { it.limitPaise > 0 } && splits.all { it.amountPaise > 0 }) { "Backup contains an invalid amount." }
    }

    private inline fun <T> List<T>.json(crossinline encode: (T) -> JSONObject): JSONArray = JSONArray().also { array -> forEach { array.put(encode(it)) } }

    private fun RawMessage.json() = JSONObject().put("id", id).put("fingerprint", fingerprint).put("sender", sender)
        .put("body", body).put("receivedAt", receivedAt).put("state", state).put("reason", reason ?: JSONObject.NULL)
    private fun Account.json() = JSONObject().put("id", id).put("name", name).put("lastDigits", lastDigits ?: JSONObject.NULL)
    private fun Category.json() = JSONObject().put("id", id).put("name", name)
    private fun MerchantRule.json() = JSONObject().put("id", id).put("merchant", merchant).put("categoryId", categoryId).put("userChosen", userChosen)
    private fun ExpenseTransaction.json() = JSONObject().put("id", id).put("amountPaise", amountPaise).put("direction", direction)
        .put("merchant", merchant).put("type", type).put("date", date).put("sourceId", sourceId ?: JSONObject.NULL)
        .put("accountId", accountId ?: JSONObject.NULL).put("categoryId", categoryId ?: JSONObject.NULL)
        .put("reference", reference ?: JSONObject.NULL).put("note", note).put("excludedFromSpending", excludedFromSpending)
        .put("balancePaise", balancePaise ?: JSONObject.NULL)
    private fun Budget.json() = JSONObject().put("id", id).put("categoryId", categoryId).put("limitPaise", limitPaise)
    private fun TransactionSplit.json() = JSONObject().put("id", id).put("transactionId", transactionId)
        .put("categoryId", categoryId).put("amountPaise", amountPaise)

    private inline fun <T> JSONObject.array(name: String, crossinline decode: JSONObject.() -> T): List<T> {
        val array = getJSONArray(name)
        require(array.length() <= MAX_ROWS) { "Backup contains too many records." }
        return List(array.length()) { index -> array.getJSONObject(index).decode() }
    }
    private fun JSONObject.rawMessage() = RawMessage(id = getLong("id"), fingerprint = getString("fingerprint"),
        sender = getString("sender"), body = getString("body"), receivedAt = getLong("receivedAt"), state = getString("state"), reason = nullableString("reason"))
    private fun JSONObject.account() = Account(id = getLong("id"), name = getString("name"), lastDigits = nullableString("lastDigits"))
    private fun JSONObject.category() = Category(id = getLong("id"), name = getString("name"))
    private fun JSONObject.merchantRule() = MerchantRule(id = getLong("id"), merchant = getString("merchant"), categoryId = getLong("categoryId"), userChosen = getBoolean("userChosen"))
    private fun JSONObject.transaction() = ExpenseTransaction(id = getLong("id"), amountPaise = getLong("amountPaise"), direction = getString("direction"),
        merchant = getString("merchant"), type = getString("type"), date = getLong("date"), sourceId = nullableLong("sourceId"),
        accountId = nullableLong("accountId"), categoryId = nullableLong("categoryId"), reference = nullableString("reference"),
        note = getString("note"), excludedFromSpending = getBoolean("excludedFromSpending"), balancePaise = nullableLong("balancePaise"))
    private fun JSONObject.budget() = Budget(id = getLong("id"), categoryId = getLong("categoryId"), limitPaise = getLong("limitPaise"))
    private fun JSONObject.transactionSplit() = TransactionSplit(id = getLong("id"), transactionId = getLong("transactionId"),
        categoryId = getLong("categoryId"), amountPaise = getLong("amountPaise"))
    private fun JSONObject.nullableString(name: String): String? = if (isNull(name)) null else getString(name)
    private fun JSONObject.nullableLong(name: String): Long? = if (isNull(name)) null else getLong(name)
    private fun java.io.InputStream.readLimited(limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            require(total <= limit) { "Backup file is too large." }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 12
        private const val BACKUP_VERSION = 1
        private const val MAX_ROWS = 250_000
        private const val MAX_BACKUP_BYTES = 50 * 1024 * 1024
        private const val PBKDF2_ITERATIONS = 600_000
        private const val KEY_BITS = 256
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private val MAGIC = "EXP1".toByteArray(Charsets.US_ASCII)
    }
}
