package com.example.expenses

object SmsFilter {
    // Expand when the user identifies additional banks or UPI providers.
    private val senderHeader = Regex("""(?i)(?:[A-Z]{2}-)?ICICI[A-Z0-9]*(?:-[ST])?""")
    private val money = Regex("""(?i)₹|\bINR\b|\bRs\.?\s*[0-9]""")
    private val event = Regex("""(?i)\b(debit(?:ed)?|credit(?:ed)?|spent|paid|payment|withdrawn|refund(?:ed)?|received|sent|deposited)\b""")
    private val sensitive = Regex("""(?i)\b(otp|one.time (?:password|code)|verification code|offer|coupon|shop now|cashback on your next)\b""")
    enum class Rejection { SENDER, SIZE, SENSITIVE, MONEY, EVENT }

    fun rejection(sender: String, body: String): Rejection? = when {
        sender.length > 40 || !senderHeader.matches(sender) -> Rejection.SENDER
        body.length > 4000 || body.toByteArray(Charsets.UTF_8).size > 7000 -> Rejection.SIZE
        sensitive.containsMatchIn(body) -> Rejection.SENSITIVE
        !money.containsMatchIn(body) -> Rejection.MONEY
        !event.containsMatchIn(body) -> Rejection.EVENT
        else -> null
    }
    fun accept(sender: String, body: String): Boolean = rejection(sender, body) == null
}
