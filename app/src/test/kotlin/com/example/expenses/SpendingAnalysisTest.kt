package com.example.expenses

import com.example.expenses.data.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class SpendingAnalysisTest {
    private val zone = ZoneId.of("UTC")
    private fun tx(id: Long, date: String, amount: Long, category: Long? = 1,
        direction: String = "DEBIT", excluded: Boolean = false) = ExpenseTransaction(
        id = id, amountPaise = amount, direction = direction, merchant = "Example",
        type = "UPI", date = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli(),
        categoryId = category, excludedFromSpending = excluded)

    @Test fun salaryWindowAndSplitsRespectBoundaries() {
        val today = LocalDate.parse("2026-12-23")
        val window = analysisWindow(today, 25, 1)
        assertEquals(LocalDate.parse("2026-11-25"), window.start)
        assertEquals(LocalDate.parse("2026-12-25"), window.end)
        val report = spendingReport(listOf(
            tx(1, "2026-11-25", 10000), tx(2, "2026-12-01", 5000),
            tx(3, "2026-12-20", 3000, excluded = true),
            tx(4, "2026-12-20", 7000, direction = "CREDIT"),
            tx(5, "2026-11-01", 2000), tx(6, "2026-12-24", 9000)
        ), listOf(Category(1, "Food"), Category(2, "Travel")),
            listOf(TransactionSplit(1, 1, 1, 6000), TransactionSplit(2, 1, 2, 4000)),
            listOf(Budget(categoryId = 1, limitPaise = 20000)), window, zone, today)
        assertEquals(15000L, report.spent)
        assertEquals(7000L, report.received)
        assertEquals(2000L, report.previousSpent)
        assertEquals(11000L, report.categories.first { it.label == "Food" }.amount)
        assertEquals(4000L, report.categories.first { it.label == "Travel" }.amount)
        assertEquals(11000L, report.budgets.single().spent)
        assertEquals(15000L, report.trend.sumOf { it.amount })
    }

    @Test fun multiMonthTrendUsesSalaryBoundaries() {
        val today = LocalDate.parse("2026-12-23")
        val window = analysisWindow(today, 25, 3)
        val report = spendingReport(listOf(tx(1, "2026-09-25", 100), tx(2, "2026-10-24", 200),
            tx(3, "2026-10-25", 300), tx(4, "2026-11-25", 400)), emptyList(), emptyList(),
            listOf(Budget(categoryId = 1, limitPaise = 1000)), window, zone, today)
        assertEquals(listOf(300L, 300L, 400L), report.trend.map { it.amount })
        assertEquals(3000L, report.budgets.single().limit)
        assertEquals(1000L, report.spent)
    }

    @Test fun lastMonthIsACompleteSalaryPeriod() {
        val window = analysisWindow(LocalDate.parse("2026-12-23"), 25, 1, 1)
        assertEquals(LocalDate.parse("2026-10-25"), window.start)
        assertEquals(LocalDate.parse("2026-11-25"), window.end)
    }

    @Test fun equalOppositePaymentsWithinSevenDaysAreExcludedFromAnalysis() {
        val today = LocalDate.parse("2026-12-23")
        val window = analysisWindow(today, 1, 1)
        val sent = tx(10, "2026-12-10", 25000, direction = "DEBIT")
        val returned = tx(11, "2026-12-16", 25000, direction = "CREDIT")
        val report = spendingReport(listOf(sent, returned), emptyList(), emptyList(), emptyList(), window, zone, today)
        assertEquals(0L, report.spent)
        assertEquals(0L, report.received)
        assertEquals(setOf(10L, 11L), returnedPaymentIds(listOf(sent, returned)))
    }

    @Test fun paymentsOutsideSevenDaysRemainInAnalysis() {
        val sent = tx(12, "2026-12-01", 25000, direction = "CREDIT")
        val returned = tx(13, "2026-12-09", 25000, direction = "DEBIT")
        assertTrue(returnedPaymentIds(listOf(sent, returned)).isEmpty())
    }
}
