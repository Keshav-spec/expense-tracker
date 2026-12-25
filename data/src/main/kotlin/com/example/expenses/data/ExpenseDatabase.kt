package com.example.expenses.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [RawMessage::class, ExpenseTransaction::class, Account::class, MerchantRule::class,
    Category::class, Budget::class, TransactionSplit::class], version = 1, exportSchema = true)
abstract class ExpenseDatabase : RoomDatabase() {
    abstract fun expenses(): ExpenseDao
}
