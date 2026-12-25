package com.example.expenses

import android.app.Application
import android.content.Context
import androidx.room.Room
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import com.example.expenses.data.ExpenseDatabase
import com.example.expenses.parser.MessageParser
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@HiltAndroidApp
class ExpenseApp : Application()

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton fun database(@ApplicationContext context: Context): ExpenseDatabase {
        System.loadLibrary("sqlcipher")
        val keyStore = EncryptedDatabase(context)
        val key = keyStore.key()
        val file = context.getDatabasePath("expenses.db")
        keyStore.migratePlainDatabase(file, key)
        val db = Room.databaseBuilder(context, ExpenseDatabase::class.java, file.absolutePath)
            .openHelperFactory(SupportOpenHelperFactory(keyStore.sqlCipherKey(key))).build()
        // Force SQLCipher to verify the installed file before deleting the retained migration copy.
        db.openHelper.writableDatabase
        context.getDatabasePath("expenses.plain.migration-backup").delete()
        return db
    }
    @Provides fun dao(db: ExpenseDatabase) = db.expenses()
    @Provides @Singleton fun parser() = MessageParser()
}
