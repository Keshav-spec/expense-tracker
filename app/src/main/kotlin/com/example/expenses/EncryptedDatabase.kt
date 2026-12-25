package com.example.expenses

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A random database key is wrapped by a non-exportable Android Keystore AES-GCM key. */
internal class EncryptedDatabase(private val context: Context) {
    fun sqlCipherKey(raw: ByteArray): ByteArray = raw.joinToString("") { "%02x".format(it) }
        .toByteArray(Charsets.UTF_8)

    fun key(): ByteArray {
        val prefs = context.getSharedPreferences("database_key", Context.MODE_PRIVATE)
        val cipherText = prefs.getString("wrapped", null)
        val ivText = prefs.getString("iv", null)
        if (cipherText != null && ivText != null) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, Base64.decode(ivText, Base64.NO_WRAP)))
            return cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP)).also { check(it.size == 32) }
        }
        check(cipherText == null && ivText == null) { "Incomplete database key record" }
        val raw = ByteArray(32).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val wrapped = cipher.doFinal(raw)
        check(prefs.edit().putString("wrapped", Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)).commit())
        return raw
    }

    fun migratePlainDatabase(databaseFile: File, passphrase: ByteArray) {
        if (!databaseFile.exists() || !databaseFile.isFile) return
        val sqlCipherKey = sqlCipherKey(passphrase)
        val alreadyEncrypted = runCatching {
            SQLiteDatabase.openDatabase(databaseFile.absolutePath, sqlCipherKey, null,
                SQLiteDatabase.OPEN_READWRITE, null, null).use { db ->
                db.rawQuery("SELECT COUNT(*) FROM raw_message", null).use { it.moveToFirst() }
            }
        }.isSuccess
        if (alreadyEncrypted) return
        val temporary = File(databaseFile.parentFile, "expenses.encrypted.${System.nanoTime()}.tmp")
        val backup = File(databaseFile.parentFile, "expenses.plain.migration-backup")
        if (!databaseFile.exists() && backup.exists()) {
            check(backup.renameTo(databaseFile)) { "Could not recover original database after interrupted migration" }
        }
        // Create and key the destination first; ATTACH can then open an existing encrypted file.
        SQLiteDatabase.openOrCreateDatabase(temporary, sqlCipherKey, null, null, null).close()
        val plain = SQLiteDatabase.openDatabase(databaseFile.absolutePath, ByteArray(0), null,
            SQLiteDatabase.OPEN_READWRITE, null, null)
        var exported: SQLiteDatabase? = null
        try {
            val rawCount = plain.rawQuery("SELECT COUNT(*) FROM raw_message", null).use { it.moveToFirst(); it.getLong(0) }
            val txCount = plain.rawQuery("SELECT COUNT(*) FROM `transaction`", null).use { it.moveToFirst(); it.getLong(0) }
            val amountTotal = plain.rawQuery("SELECT COALESCE(SUM(amountPaise), 0) FROM `transaction`", null).use { it.moveToFirst(); it.getLong(0) }
            val version = plain.version
            val escapedPath = temporary.absolutePath.replace("'", "''")
            val keyHex = String(sqlCipherKey, Charsets.UTF_8)
            plain.execSQL("ATTACH DATABASE '$escapedPath' AS encrypted KEY '$keyHex'")
            val attachmentNames = plain.rawQuery("PRAGMA database_list", null).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(1)) }
            }
            check(attachmentNames.contains("encrypted")) { "SQLCipher did not attach the encrypted migration target" }
            plain.rawQuery("SELECT sqlcipher_export('encrypted')", null).use { it.moveToFirst() }
            plain.execSQL("DETACH DATABASE encrypted")
            plain.close()
            File(databaseFile.absolutePath + "-wal").delete()
            File(databaseFile.absolutePath + "-shm").delete()
            exported = SQLiteDatabase.openDatabase(temporary.absolutePath, sqlCipherKey, null,
                SQLiteDatabase.OPEN_READWRITE, null, null)
            exported.version = version
            val encryptedRaw = exported.rawQuery("SELECT COUNT(*) FROM raw_message", null).use { it.moveToFirst(); it.getLong(0) }
            val encryptedTx = exported.rawQuery("SELECT COUNT(*) FROM `transaction`", null).use { it.moveToFirst(); it.getLong(0) }
            val encryptedTotal = exported.rawQuery("SELECT COALESCE(SUM(amountPaise), 0) FROM `transaction`", null).use { it.moveToFirst(); it.getLong(0) }
            check(rawCount == encryptedRaw && txCount == encryptedTx && amountTotal == encryptedTotal) {
                "Database migration verification failed"
            }
            exported.close()
            exported = null
            if (backup.exists()) check(backup.delete())
            check(databaseFile.renameTo(backup)) { "Could not preserve original database" }
            if (!temporary.renameTo(databaseFile)) {
                backup.renameTo(databaseFile)
                error("Could not install encrypted database")
            }
            // Keep the verified original until the encrypted Room database has opened successfully.
        } catch (failure: Throwable) {
            runCatching { exported?.close() }
            runCatching { plain.close() }
            temporary.delete()
            throw failure
        }
    }

    private fun wrappingKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    companion object { private const val KEY_ALIAS = "sms-expense-db-wrap-v1" }
}
