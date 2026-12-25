package com.example.expenses

/**
 * Suggested labels for known payees. A user's saved merchant rule is checked by the repository first.
 */
fun suggestedCategoryName(merchant: String, body: String, paymentType: String): String? {
    fun matches(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(merchant)
    return when {
        matches("""(?:^|[^a-z0-9])(?:uber|ola|rapido|repido|metro|fuel|petrol|diesel|cab|taxi)(?:[^a-z0-9]|$)""") -> "Transport"
        matches("""(?:^|[^a-z0-9])(?:zomato|swiggy|eatsure|domino'?s|mcdonald'?s|restaurant|cafe|coffee|bakery|pizza|food|dining)(?:[^a-z0-9]|$)""") -> "Food"
        matches("""(?:^|[^a-z0-9])(?:amazon|flipkart|blinkit|zepto|myntra)(?:[^a-z0-9]|$)""") -> "Shopping"
        matches("""(?:^|[^a-z0-9])(?:electric|broadband|utility|jio|airtel)(?:[^a-z0-9]|$)""") -> "Bills"
        matches("""(?:^|[^a-z0-9])(?:pharmacy|hospital|clinic)(?:[^a-z0-9]|$)""") -> "Health"
        paymentType.equals("UPI", ignoreCase = true) &&
            (Regex(""";\s*[^;.]+?\s+credited\b""", RegexOption.IGNORE_CASE).containsMatchIn(body) ||
                Regex("""\bfrom\s+[^;,\n]+?\s+UPI\s*:""", RegexOption.IGNORE_CASE).containsMatchIn(body)) -> "Personal"
        else -> null
    }
}
