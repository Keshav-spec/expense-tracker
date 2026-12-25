package com.example.expenses.parser

import org.junit.Assert.*
import org.junit.Test

class MessageParserTest {
    private val parser = MessageParser()
    @Test fun ignoresBalanceWhenExtractingTransactionAmount() {
        val result = parser.parse("INR 42.50 debited to MEADOW CAFE via UPI Ref 123456789012. Avl Bal INR 900.00") as ParseResult.Transaction
        assertEquals(4250L, result.amountPaise)
        assertEquals(90000L, result.balancePaise)
    }
    @Test fun iciciDebitAndFutureAutopay() {
        val result = parser.parse("ICICI Bank Acct XX123 debited for Rs 100.00 on 05-Dec-26; sample atm hpy credited. UPI:123456XXXXXX", "VM-ICICIB-S") as ParseResult.Transaction
        assertEquals(10000L, result.amountPaise)
        assertEquals(Direction.DEBIT, result.direction)
        assertEquals("123", result.accountLastDigits)
        assertEquals(java.time.LocalDate.of(2026, 12, 5), result.date)
        assertTrue(parser.parse("ICICI Bank SAVINGS Account XX123 will be debited for Rs 149.00 on 22-Dec-26 towards Autopay for Example, UPI Mandate", "ICICIB") is ParseResult.Review)
    }
    @Test fun parsesDebitInPaise() {
        val result = parser.parse("INR 125.50 debited to MEADOW CAFE via UPI Ref 123456789012") as ParseResult.Transaction
        assertEquals(12550L, result.amountPaise)
        assertEquals(Direction.DEBIT, result.direction)
        assertEquals("123456789012", result.reference)
    }
    @Test fun ignoresOtpAndPromotion() {
        assertTrue(parser.parse("Your OTP is 123456. Do not share.") is ParseResult.Ignore)
        assertTrue(parser.parse("Get INR 500 cashback on your next purchase!") is ParseResult.Ignore)
    }
    @Test fun separatesFailureAndFuture() {
        assertTrue(parser.parse("INR 50 payment failed") is ParseResult.Review)
        assertTrue(parser.parse("INR 50 will be debited tomorrow") is ParseResult.Review)
    }
    @Test fun creditAndRefund() {
        val result = parser.parse("INR 200 credited as refund") as ParseResult.Transaction
        assertEquals(Direction.CREDIT, result.direction)
        assertEquals("REFUND", result.type)
    }
}
