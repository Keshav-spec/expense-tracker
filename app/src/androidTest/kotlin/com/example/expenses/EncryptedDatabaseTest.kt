package com.example.expenses

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.database.sqlite.SQLiteDatabase as PlainSQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {
    @Test fun encryptedFileCannotBeOpenedWithoutTheKey() {
        System.loadLibrary("sqlcipher")
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File(context.cacheDir, "cipher-test-${System.nanoTime()}.db")
        val key = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
        val db = SQLiteDatabase.openDatabase(file.absolutePath, key, null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY, null, null)
        db.rawExecSQL("CREATE TABLE secret_sample (value TEXT)")
        db.close()
        try {
            assertFalse(file.readBytes().take(16).toByteArray().contentEquals("SQLite format 3\u0000".toByteArray()))
            val wrongKey = ByteArray(32) { 7 }
            try {
                SQLiteDatabase.openDatabase(file.absolutePath, wrongKey, null,
                    SQLiteDatabase.OPEN_READWRITE, null, null).close()
                fail("Database opened with an incorrect key")
            } catch (_: Exception) {
                // Expected: the file is encrypted and the key is required.
            }
        } finally { file.delete() }
    }

    @Test fun plaintextMigrationPreservesCountsAndAmountsThenEncryptsFile() {
        System.loadLibrary("sqlcipher")
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File(context.getDatabasePath("migration-tests").parentFile, "migration-test-${System.nanoTime()}.db")
        val backup = File(file.parentFile, "expenses.plain.migration-backup")
        val key = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
        val plain = PlainSQLiteDatabase.openOrCreateDatabase(file, null)
        plain.execSQL("CREATE TABLE raw_message (id INTEGER PRIMARY KEY, body TEXT)")
        plain.execSQL("CREATE TABLE `transaction` (id INTEGER PRIMARY KEY, amountPaise INTEGER)")
        plain.execSQL("INSERT INTO raw_message VALUES (1, 'fictional')")
        plain.execSQL("INSERT INTO `transaction` VALUES (1, 12345)")
        plain.version = 1
        plain.close()
        try {
            EncryptedDatabase(context).migratePlainDatabase(file, key)
            val encrypted = SQLiteDatabase.openDatabase(file.absolutePath, EncryptedDatabase(context).sqlCipherKey(key), null, SQLiteDatabase.OPEN_READWRITE, null, null)
            try {
                assertEquals(1L, encrypted.rawQuery("SELECT COUNT(*) FROM raw_message", null).use { it.moveToFirst(); it.getLong(0) })
                assertEquals(12345L, encrypted.rawQuery("SELECT SUM(amountPaise) FROM `transaction`", null).use { it.moveToFirst(); it.getLong(0) })
            } finally { encrypted.close() }
            assertFalse(file.readBytes().take(16).toByteArray().contentEquals("SQLite format 3\u0000".toByteArray()))
        } finally {
            file.delete()
            file.parentFile.listFiles()?.filter { it.name.startsWith("expenses.encrypted.") && it.name.endsWith(".tmp") }
                ?.forEach(File::delete)
            backup.delete()
        }
    }
}
