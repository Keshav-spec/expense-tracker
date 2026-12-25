package com.example.expenses

import com.example.expenses.data.*
import java.time.*

data class AnalysisWindow(val start: LocalDate, val end: LocalDate, val previousStart: LocalDate) {
    fun contains(date: LocalDate) = !date.isBefore(start) && date.isBefore(end)
}

fun analysisWindow(today: LocalDate, salaryDay: Int, periods: Int, offset: Int = 0): AnalysisWindow {
    require(salaryDay in 1..28 && periods in 1..12 && offset >= 0)
    val current = if (today.dayOfMonth >= salaryDay) today.withDayOfMonth(salaryDay)
        else today.minusMonths(1).withDayOfMonth(salaryDay)
    val end = current.plusMonths(1).minusMonths(offset.toLong())
    val start = end.minusMonths(periods.toLong())
    return AnalysisWindow(start, end, start.minusMonths(periods.toLong()))
}

data class AnalysisSlice(val label: String, val amount: Long)
data class TrendPoint(val label: String, val amount: Long)
data class BudgetUsage(val name: String, val spent: Long, val limit: Long)
data class SpendingReport(
    val spent: Long,
    val received: Long,
    val previousSpent: Long,
    val count: Int,
    val categories: List<AnalysisSlice>,
    val paymentTypes: List<AnalysisSlice>,
    val merchants: List<AnalysisSlice>,
    val trend: List<TrendPoint>,
    val budgets: List<BudgetUsage>
)

/** Matches equal and opposite payments to the same counterparty within seven days. */
fun returnedPaymentIds(transactions: List<ExpenseTransaction>): Set<Long> {
    val excluded = mutableSetOf<Long>()
    val ordered = transactions.sortedBy { it.date }
    for (i in ordered.indices) {
        val payment = ordered[i]
        if (payment.id in excluded || payment.excludedFromSpending) continue
        val merchant = payment.merchant.trim().replace(Regex("\\s+"), " ").lowercase()
        if (merchant.isBlank()) continue
        val counterpart = ordered.drop(i + 1).firstOrNull { candidate ->
            candidate.id !in excluded && !candidate.excludedFromSpending &&
                candidate.direction != payment.direction && candidate.amountPaise == payment.amountPaise &&
                candidate.date - payment.date <= 7L * 24 * 60 * 60 * 1000 &&
                candidate.merchant.trim().replace(Regex("\\s+"), " ").lowercase() == merchant
        }
        if (counterpart != null) {
            excluded += payment.id
            excluded += counterpart.id
        }
    }
    return excluded
}

fun spendingReport(
    transactions: List<ExpenseTransaction>,
    categories: List<Category>,
    splits: List<TransactionSplit>,
    budgets: List<Budget>,
    window: AnalysisWindow,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone)
): SpendingReport {
    fun date(tx: ExpenseTransaction) = Instant.ofEpochMilli(tx.date).atZone(zone).toLocalDate()
    fun spending(tx: ExpenseTransaction) = tx.direction == "DEBIT" && !tx.excludedFromSpending
    val returned = returnedPaymentIds(transactions)
    val selected = transactions.filter { it.id !in returned && window.contains(date(it)) && !date(it).isAfter(today) }
    val debits = selected.filter(::spending)
    // Refund SMS are credits, so subtract them from expense totals instead of treating
    // them as income. Limit the offset to debits in the same period and merchant.
    val refundsByMerchant = selected.filter {
        it.direction == "CREDIT" && !it.excludedFromSpending && it.type.equals("REFUND", ignoreCase = true)
    }.groupBy { it.merchant.trim().lowercase() }.mapValues { (_, rows) -> rows.sumOf { it.amountPaise } }.toMutableMap()
    val netDebits = debits.map { tx ->
        val key = tx.merchant.trim().lowercase()
        val refund = minOf(tx.amountPaise, refundsByMerchant[key] ?: 0L)
        refundsByMerchant[key] = (refundsByMerchant[key] ?: 0L) - refund
        tx.copy(amountPaise = tx.amountPaise - refund)
    }.filter { it.amountPaise > 0 }
    val elapsed = java.time.temporal.ChronoUnit.DAYS.between(window.start, minOf(window.end, today.plusDays(1))).coerceAtLeast(0)
    val previousEnd = minOf(window.start, window.previousStart.plusDays(elapsed))
    val previous = transactions.filter { it.id !in returned && spending(it) && !date(it).isBefore(window.previousStart) && date(it).isBefore(previousEnd) }
    val categoryNames = categories.associate { it.id to it.name }
    val splitMap = splits.groupBy { it.transactionId }
    val categoryTotals = mutableMapOf<Long?, Long>()
    for (tx in netDebits) {
        val parts = splitMap[tx.id].orEmpty()
        if (parts.isEmpty()) categoryTotals[tx.categoryId] = (categoryTotals[tx.categoryId] ?: 0L) + tx.amountPaise
        else for (part in parts) categoryTotals[part.categoryId] = (categoryTotals[part.categoryId] ?: 0L) + part.amountPaise
    }
    fun slices(values: Map<String, Long>) = values.map { AnalysisSlice(it.key, it.value) }.sortedByDescending { it.amount }
    val categorySlices = categoryTotals.map { (id, value) -> AnalysisSlice(categoryNames[id] ?: "Uncategorised", value) }
        .sortedByDescending { it.amount }
    val types = netDebits.groupBy { it.type }.mapValues { (_, rows) -> rows.sumOf { it.amountPaise } }
    val merchants = netDebits.groupBy { it.merchant.trim().ifBlank { "Unknown merchant" } }
        .mapValues { (_, rows) -> rows.sumOf { it.amountPaise } }
    val dayCount = java.time.temporal.ChronoUnit.DAYS.between(window.start, window.end)
    val trend = if (dayCount <= 32) {
        val daily = netDebits.groupBy(::date).mapValues { (_, rows) -> rows.sumOf { it.amountPaise } }
        val visibleDays = java.time.temporal.ChronoUnit.DAYS.between(window.start, minOf(window.end, today.plusDays(1))).coerceAtLeast(0)
        (0 until visibleDays).map { offset ->
            val d = window.start.plusDays(offset)
            TrendPoint("${d.dayOfMonth} ${d.month.name.lowercase().take(3).replaceFirstChar { it.uppercase() }}", daily[d] ?: 0L)
        }
    } else {
        val grouped = netDebits.groupBy { tx ->
            val d = date(tx)
            val months = java.time.temporal.ChronoUnit.MONTHS.between(window.start.withDayOfMonth(1), d.withDayOfMonth(1))
            val candidate = window.start.plusMonths(months)
            if (d.isBefore(candidate)) candidate.minusMonths(1) else candidate
        }.mapValues { (_, rows) -> rows.sumOf { it.amountPaise } }
        val count = java.time.temporal.ChronoUnit.MONTHS.between(window.start, window.end)
        (0 until count).map { i ->
            val d = window.start.plusMonths(i)
            TrendPoint("${d.month.name.lowercase().take(3).replaceFirstChar { it.uppercase() }} ${d.year}", grouped[d] ?: 0L)
        }
    }
    // Budget limits repeat each salary month. Compare with the selected window's number of months.
    val months = java.time.temporal.ChronoUnit.MONTHS.between(window.start, window.end).coerceAtLeast(1)
    return SpendingReport(netDebits.sumOf { it.amountPaise }, selected.filter { it.direction == "CREDIT" && !it.excludedFromSpending && !it.type.equals("REFUND", ignoreCase = true) }.sumOf { it.amountPaise },
        previous.sumOf { it.amountPaise }, netDebits.size, categorySlices, slices(types), slices(merchants), trend,
        budgets.map { BudgetUsage(categoryNames[it.categoryId] ?: "Uncategorised", categoryTotals[it.categoryId] ?: 0L,
            it.limitPaise * months) }.sortedByDescending { it.spent })
}
