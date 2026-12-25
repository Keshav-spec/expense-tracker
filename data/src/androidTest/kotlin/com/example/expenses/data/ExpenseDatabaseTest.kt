package com.example.expenses.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExpenseDatabaseTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ExpenseDatabase::class.java).build()
    @After fun close() = db.close()

    @Test fun duplicateMessagesAreIgnoredAndSourceIsLinked() = runBlocking {
        val dao = db.expenses()
        val raw = RawMessage(fingerprint = "fictional-fingerprint", sender = "TESTBK", body = "Fictional debit", receivedAt = 1)
        val id = dao.insertRaw(raw)
        assertTrue(id > 0)
        assertEquals(-1L, dao.insertRaw(raw))
        val transaction = dao.insertTransaction(ExpenseTransaction(amountPaise = 12345, direction = "DEBIT",
            merchant = "Example", type = "BANK", date = 1, sourceId = id))
        assertTrue(transaction > 0)
        assertEquals(transaction, dao.possibleDuplicate(12345, "DEBIT", 0, 2, "Example")?.id)
        dao.clearAll()
    }
}
