package com.example.expenses.parser

import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

enum class Direction { DEBIT, CREDIT }

sealed interface ParseResult {
    data class Transaction(
        val amountPaise: Long,
        val direction: Direction,
        val merchant: String?,
        val type: String,
        val reference: String?,
        val accountLastDigits: String?,
        val date: LocalDate? = null,
        val balancePaise: Long? = null
    ) : ParseResult
    data class Review(val reason: String) : ParseResult
    data class Ignore(val reason: String) : ParseResult
}

/** Named groups may be amount, merchant, reference and account. Templates are tried in order. */
data class BankTemplate(
    val sender: Regex,
    val pattern: Regex,
    val direction: Direction,
    val type: String
)

class MessageParser(private val templates: List<BankTemplate> = bankTemplates) {
    companion object {
        private val dateFormat = DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern("dd-MMM-uu").toFormatter(Locale.ENGLISH)
        val bankTemplates = listOf(
            BankTemplate(
                Regex("(?i)(?:[A-Z]{2}-)?ICICI[A-Z0-9]*(?:-[ST])?"),
                Regex("""(?i)ICICI Bank (?:SAVINGS )?(?:Acct|Account)\s+XX(?<account>[0-9]{3,4})\s+debited for Rs\.?\s*(?<amount>[0-9]+(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?)\s+on\s+(?<date>[0-9]{2}-[A-Z]{3}-[0-9]{2})\b(?:;\s*(?<merchant>[A-Z0-9][A-Z0-9_@.'& -]{0,60}?)\s+credited\b)?"""),
                Direction.DEBIT, "BANK"
            )
        )
    }
    private val otp = Regex("""\b(otp|one.time (?:password|code)|verification code)\b""", RegexOption.IGNORE_CASE)
    private val promotion = Regex("""\b(offer|sale|coupon|shop now|cashback on your next|win up to)\b""", RegexOption.IGNORE_CASE)
    private val uncertain = Regex("""\b(failed|failure|declined|reversed|reversal|will be|scheduled|pending|not debited|not credited)\b""", RegexOption.IGNORE_CASE)
    private val amount = Regex("""(?:₹|\bINR\b|\bRs\.?\s*)\s*([0-9]+(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?)(?![0-9.,])""", RegexOption.IGNORE_CASE)
    private val balanceLabel = Regex("""(?i)\b(?:avl\.?\s*bal(?:ance)?\.?|available balance|closing balance|balance)\s*[:=-]?\s*""")
    private val datePattern = Regex("""\b[0-9]{2}-[A-Za-z]{3}-[0-9]{2}\b""")
    private val debit = Regex("""\b(debited|spent|paid|withdrawn|sent)\b""", RegexOption.IGNORE_CASE)
    private val credit = Regex("""\b(credited|received|deposited|refunded)\b""", RegexOption.IGNORE_CASE)
    private val ref = Regex("""\b(?:ref(?:erence)?|rrn|utr)(?:\s*(?:no\.?|id|number))?\s*[:#-]?\s*([a-z0-9]{6,})""", RegexOption.IGNORE_CASE)
    private val account = Regex("""\b(?:a/c|acct|account|card)\s*(?:no\.?|ending(?: in)?)?\s*[*xX-]*([0-9]{4})\b""", RegexOption.IGNORE_CASE)
    private val merchant = Regex("""\b(?:to|at|from)\s+([A-Z][A-Z0-9 &.-]{1,45}?)(?=\s+(?:via|on|ref|rrn|utr|avl|bal|using|upi)\b|[;,\n]|$)""", RegexOption.IGNORE_CASE)

    fun parse(body: String, sender: String = ""): ParseResult {
        if (otp.containsMatchIn(body)) return ParseResult.Ignore("OTP")
        if (promotion.containsMatchIn(body)) return ParseResult.Ignore("Promotion")
        if (uncertain.containsMatchIn(body)) return ParseResult.Review("Failed, reversed or pending")
        for (template in templates) {
            if (!template.sender.matches(sender)) continue
            val match = template.pattern.find(body) ?: continue
            fun field(name: String) = runCatching { match.groups[name]?.value }.getOrNull()
            val value = toPaise(field("amount") ?: continue) ?: continue
            val date = field("date")?.let { runCatching { LocalDate.parse(it, dateFormat) }.getOrNull() }
            return ParseResult.Transaction(value, template.direction, field("merchant")?.cleanCounterparty(), typeFor(body, template.type),
                field("reference"), field("account"), date)
        }
        val balanceStart = balanceLabel.find(body)?.range?.last?.plus(1)
        val allAmounts = amount.findAll(body).toList()
        val balanceMatch = allAmounts.firstOrNull { it.range.first == balanceStart }
        val balance = balanceMatch?.groupValues?.get(1)?.let { toPaise(it) }
        val amounts = allAmounts.filter { it != balanceMatch }
        if (amounts.size != 1) return ParseResult.Review("Missing or ambiguous amount")
        val value = toPaise(amounts.single().groupValues[1]) ?: return ParseResult.Review("Invalid amount")
        val isDebit = debit.containsMatchIn(body)
        val isCredit = credit.containsMatchIn(body)
        if (isDebit == isCredit) return ParseResult.Review("Ambiguous direction")
        val type = when {
            Regex("""\brefund(?:ed)?\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "REFUND"
            Regex("""\batm\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "ATM"
            Regex("""\bupi\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "UPI"
            Regex("""\bcard\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "CARD"
            else -> "BANK"
        }
        return ParseResult.Transaction(value, if (isDebit) Direction.DEBIT else Direction.CREDIT,
            merchant.find(body)?.groupValues?.get(1)?.cleanCounterparty(), typeFor(body, type), ref.find(body)?.groupValues?.get(1),
            account.find(body)?.groupValues?.get(1),
            datePattern.find(body)?.value?.let { runCatching { LocalDate.parse(it, dateFormat) }.getOrNull() }, balance)
    }

    private fun toPaise(text: String): Long? = runCatching {
        BigDecimal(text.replace(",", "")).movePointRight(2).longValueExact().also { require(it > 0) }
    }.getOrNull()

    private fun typeFor(body: String, fallback: String): String = when {
        Regex("""\brefund(?:ed)?\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "REFUND"
        Regex("""\bupi\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "UPI"
        Regex("""\batm\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "ATM"
        Regex("""\bcard\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "CARD"
        else -> fallback
    }
}

private fun String.cleanCounterparty(): String = trim().trimEnd('.', ',', ';', ':').replace(Regex("""\s+"""), " ")
