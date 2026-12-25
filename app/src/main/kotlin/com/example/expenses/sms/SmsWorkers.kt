package com.example.expenses.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.work.*
import com.example.expenses.ExpenseRepository
import com.example.expenses.SmsFilter
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

const val SMS_WORK_TAG = "sms-processing"

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WorkerDependencies { fun repository(): ExpenseRepository }

private fun Context.repository() =
    EntryPointAccessors.fromApplication(applicationContext, WorkerDependencies::class.java).repository()

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (parts.isEmpty()) return
        val sender = parts.first().originatingAddress ?: return
        val body = parts.joinToString("") { it.messageBody.orEmpty() }
        // WorkManager stores only the encrypted Room row ID, never the SMS body or sender.
        if (!SmsFilter.accept(sender, body)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val id = context.repository().stageMessage(sender, body, parts.first().timestampMillis) ?: return@launch
                WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<SmsWorker>()
                    .setInputData(workDataOf("rawId" to id)).addTag(SMS_WORK_TAG).build())
            } finally { pending.finish() }
        }
    }
}

class SmsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val rawId = inputData.getLong("rawId", -1L)
        if (rawId <= 0) return Result.failure()
        applicationContext.repository().processRawMessage(rawId)
        return Result.success()
    }
}

class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val since = inputData.getLong("since", 0)
        val resolver = applicationContext.contentResolver
        val uri = Telephony.Sms.Inbox.CONTENT_URI
        var lastId = 0L
        var scanned = 0
        var accepted = 0
        val rejected = SmsFilter.Rejection.entries.associateWith { 0 }.toMutableMap()
        fun summary() = workDataOf("scanned" to scanned, "accepted" to accepted,
            *rejected.map { (reason, count) -> reason.name to count }.toTypedArray())
        try {
            while (!isStopped) {
                val rows = mutableListOf<Triple<String, String, Long>>()
                var count = 0
                resolver.query(uri, arrayOf("_id", "address", "body", "date"),
                    "date >= ? AND _id > ?", arrayOf(since.toString(), lastId.toString()), "_id ASC")?.use { cursor ->
                    while (cursor.moveToNext() && count < 100) {
                        lastId = cursor.getLong(0)
                        count++
                        val sender = cursor.getString(1).orEmpty()
                        val body = cursor.getString(2).orEmpty()
                        val reason = SmsFilter.rejection(sender, body)
                        if (reason == null) rows.add(Triple(sender, body, cursor.getLong(3)))
                        else rejected[reason] = rejected.getValue(reason) + 1
                    }
                }
                scanned += count
                for ((sender, body, time) in rows) {
                    applicationContext.repository().ingest(sender, body, time)
                    accepted++
                }
                setProgress(summary())
                if (count < 100) break
            }
            Result.success(summary())
        } catch (_: SecurityException) {
            Result.failure()
        }
    }

    companion object {
        const val NAME = "sms-history-import"
        fun enqueue(context: Context, days: Int) {
            val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong())
            val request = OneTimeWorkRequestBuilder<ImportWorker>().setInputData(workDataOf("since" to since)
                ).addTag(SMS_WORK_TAG).build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
