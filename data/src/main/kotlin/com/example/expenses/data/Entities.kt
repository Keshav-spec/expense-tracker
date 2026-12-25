package com.example.expenses.data

import androidx.room.*

@Entity(tableName = "raw_message", indices = [Index(value = ["fingerprint"], unique = true)])
data class RawMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    val state: String = "REVIEW",
    val reason: String? = null
)

@Entity(tableName = "account")
data class Account(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val lastDigits: String?)

@Entity(tableName = "category")
data class Category(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(tableName = "merchant_rule", foreignKeys = [
    ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.CASCADE)
], indices = [Index(value = ["merchant"], unique = true), Index("categoryId")])
data class MerchantRule(@PrimaryKey(autoGenerate = true) val id: Long = 0, val merchant: String, val categoryId: Long, val userChosen: Boolean)

@Entity(tableName = "transaction", foreignKeys = [
    ForeignKey(entity = RawMessage::class, parentColumns = ["id"], childColumns = ["sourceId"], onDelete = ForeignKey.SET_NULL),
    ForeignKey(entity = Account::class, parentColumns = ["id"], childColumns = ["accountId"], onDelete = ForeignKey.SET_NULL),
    ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.SET_NULL)
], indices = [Index("sourceId"), Index("accountId"), Index("date"), Index("categoryId"), Index("reference")])
data class ExpenseTransaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountPaise: Long,
    val direction: String,
    val merchant: String,
    val type: String,
    val date: Long,
    val sourceId: Long? = null,
    val accountId: Long? = null,
    val categoryId: Long? = null,
    val reference: String? = null,
    val note: String = "",
    val excludedFromSpending: Boolean = false,
    val balancePaise: Long? = null
)

data class UnnamedPayeeTransaction(val transactionId: Long, val sender: String, val body: String)

@Entity(tableName = "budget", foreignKeys = [
    ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.CASCADE)
], indices = [Index(value = ["categoryId"], unique = true)])
data class Budget(@PrimaryKey(autoGenerate = true) val id: Long = 0, val categoryId: Long, val limitPaise: Long)

@Entity(tableName = "transaction_split", foreignKeys = [
    ForeignKey(entity = ExpenseTransaction::class, parentColumns = ["id"], childColumns = ["transactionId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(entity = Category::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.CASCADE)
], indices = [Index("transactionId"), Index("categoryId")])
data class TransactionSplit(@PrimaryKey(autoGenerate = true) val id: Long = 0, val transactionId: Long, val categoryId: Long, val amountPaise: Long)
