package com.example.expenses

import org.junit.Assert.*
import org.junit.Test

class SmsFilterTest {
    @Test fun acceptsBankTransactionsAndScheduledNotices() {
        assertTrue(SmsFilter.accept("VM-ICICIB", "ICICI Bank Acct XX123 debited for Rs 100.00"))
        assertTrue(SmsFilter.accept("VM-ICICIB-S", "ICICI Bank Acct XX123 debited for Rs 100.00"))
        assertTrue(SmsFilter.accept("AD-ICICIB-T", "ICICI Bank Acct XX123 debited for Rs 100.00"))
        assertFalse(SmsFilter.accept("AD-ICICIB-P", "INR 100 paid"))
        assertTrue(SmsFilter.accept("ICICIB", "ICICI Bank Account XX123 will be debited for Rs 149.00"))
    }
    @Test fun rejectsOtpPromotionsAndUnrelatedSenders() {
        assertFalse(SmsFilter.accept("ICICIB", "OTP for payment of INR 100 is 123456"))
        assertFalse(SmsFilter.accept("ICICIB", "Get an offer on INR 100 spent"))
        assertFalse(SmsFilter.accept("SHOP", "INR 100 paid"))
    }
}
