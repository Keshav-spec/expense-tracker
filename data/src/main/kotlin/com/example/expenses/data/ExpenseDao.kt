package com.example.expenses.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ExpenseDao {
    @Query("SELECT * FROM raw_message ORDER BY id") abstract suspend fun allRawMessages(): List<RawMessage>
    @Query("SELECT * FROM account ORDER BY id") abstract suspend fun allAccounts(): List<Account>
    @Query("SELECT * FROM category ORDER BY id") abstract suspend fun allCategories(): List<Category>
    @Query("SELECT * FROM merchant_rule ORDER BY id") abstract suspend fun allMerchantRules(): List<MerchantRule>
    @Query("SELECT * FROM `transaction` ORDER BY id") abstract suspend fun allTransactions(): List<ExpenseTransaction>
    @Query("SELECT * FROM budget ORDER BY id") abstract suspend fun allBudgets(): List<Budget>
    @Query("SELECT * FROM transaction_split ORDER BY id") abstract suspend fun allSplits(): List<TransactionSplit>
    @Insert abstract suspend fun restoreRawMessages(values: List<RawMessage>)
    @Insert abstract suspend fun restoreAccounts(values: List<Account>)
    @Insert abstract suspend fun restoreCategories(values: List<Category>)
    @Insert abstract suspend fun restoreMerchantRules(values: List<MerchantRule>)
    @Insert abstract suspend fun restoreTransactions(values: List<ExpenseTransaction>)
    @Insert abstract suspend fun restoreBudgets(values: List<Budget>)
    @Insert abstract suspend fun restoreSplits(values: List<TransactionSplit>)
    @Query("SELECT * FROM `transaction` ORDER BY date DESC, id DESC")
    abstract fun transactions(): Flow<List<ExpenseTransaction>>
    @Query("""SELECT `transaction`.id AS transactionId, raw_message.sender AS sender, raw_message.body AS body
        FROM `transaction` INNER JOIN raw_message ON raw_message.id = `transaction`.sourceId
        WHERE `transaction`.merchant = 'Unknown merchant'""")
    abstract suspend fun transactionsWithUnknownPayee(): List<UnnamedPayeeTransaction>
    @Query("SELECT * FROM raw_message WHERE state = 'REVIEW' ORDER BY receivedAt DESC")
    abstract fun reviews(): Flow<List<RawMessage>>
    @Query("SELECT * FROM category ORDER BY name")
    abstract fun categories(): Flow<List<Category>>
    @Query("SELECT * FROM budget")
    abstract fun budgets(): Flow<List<Budget>>
    @Query("SELECT * FROM transaction_split")
    abstract fun splits(): Flow<List<TransactionSplit>>
    @Insert abstract suspend fun insertTransaction(value: ExpenseTransaction): Long
    @Insert abstract suspend fun insertAccount(value: Account): Long
    @Query("SELECT * FROM account WHERE name = :name AND lastDigits = :digits LIMIT 1")
    abstract suspend fun accountNamed(name: String, digits: String): Account?
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertRaw(value: RawMessage): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putCategory(value: Category): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putBudget(value: Budget): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun putRule(value: MerchantRule): Long
    @Insert abstract suspend fun insertSplits(values: List<TransactionSplit>)
    @Query("DELETE FROM transaction_split WHERE transactionId = :id") abstract suspend fun deleteSplits(id: Long)
    @Query("SELECT * FROM transaction_split WHERE transactionId = :id") abstract suspend fun transactionSplits(id: Long): List<TransactionSplit>
    @Query("SELECT * FROM merchant_rule WHERE merchant = :merchant LIMIT 1") abstract suspend fun rule(merchant: String): MerchantRule?
    @Query("SELECT * FROM category WHERE name = :name LIMIT 1") abstract suspend fun categoryNamed(name: String): Category?
    @Query("SELECT * FROM `transaction` WHERE reference = :ref AND amountPaise = :amount AND direction = :direction LIMIT 1")
    abstract suspend fun byReference(ref: String, amount: Long, direction: String): ExpenseTransaction?
    @Query("SELECT * FROM `transaction` WHERE amountPaise = :amount AND direction = :direction AND date BETWEEN :start AND :end AND merchant = :merchant LIMIT 1")
    abstract suspend fun possibleDuplicate(amount: Long, direction: String, start: Long, end: Long, merchant: String): ExpenseTransaction?
    @Query("UPDATE raw_message SET state = :state, reason = :reason WHERE id = :id")
    abstract suspend fun setRawState(id: Long, state: String, reason: String?)
    @Query("SELECT * FROM raw_message WHERE id = :id") abstract suspend fun rawById(id: Long): RawMessage?
    @Query("UPDATE `transaction` SET categoryId = :categoryId WHERE id = :id") abstract suspend fun setCategory(id: Long, categoryId: Long)
    @Query("UPDATE `transaction` SET categoryId = :categoryId WHERE lower(trim(merchant)) = lower(trim(:merchant))")
    abstract suspend fun setMerchantCategory(merchant: String, categoryId: Long)
    @Query("UPDATE `transaction` SET note = :note WHERE id = :id") abstract suspend fun setNote(id: Long, note: String)
    @Query("UPDATE `transaction` SET merchant = :merchant WHERE id = :id")
    abstract suspend fun setMerchant(id: Long, merchant: String)
    @Query("UPDATE `transaction` SET type = :type WHERE id = :id")
    abstract suspend fun setType(id: Long, type: String)
    @Query("UPDATE `transaction` SET excludedFromSpending = :excluded WHERE id = :id")
    abstract suspend fun setExcluded(id: Long, excluded: Boolean)
    @Query("DELETE FROM `transaction`") abstract suspend fun clearTransactions()
    @Query("DELETE FROM raw_message") abstract suspend fun clearRaw()
    @Query("DELETE FROM merchant_rule") abstract suspend fun clearRules()
    @Query("DELETE FROM budget") abstract suspend fun clearBudgets()
    @Query("DELETE FROM category") abstract suspend fun clearCategories()
    @Query("DELETE FROM account") abstract suspend fun clearAccounts()
    @Query("DELETE FROM transaction_split") abstract suspend fun clearSplits()
    @Transaction open suspend fun clearAll() {
        clearSplits(); clearTransactions(); clearRaw(); clearRules(); clearBudgets(); clearCategories(); clearAccounts()
    }
}
