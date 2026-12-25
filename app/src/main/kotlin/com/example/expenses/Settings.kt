package com.example.expenses

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.expenseSettings by preferencesDataStore("settings")

@Singleton
class Settings @Inject constructor(@ApplicationContext private val context: Context) {
    private val salaryDayKey = intPreferencesKey("salary_day")
    val salaryDay = context.expenseSettings.data.map { it[salaryDayKey] ?: 1 }
    suspend fun setSalaryDay(day: Int) {
        require(day in 1..28)
        context.expenseSettings.edit { it[salaryDayKey] = day }
    }
    suspend fun clear() { context.expenseSettings.edit { it.clear() } }
}
