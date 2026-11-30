package app.spendsense.capture

import android.content.Context
import android.provider.Telephony
import app.spendsense.core.parser.BankDirectory
import app.spendsense.core.parser.SmsMessage
import app.spendsense.core.parser.capture.SmsInbox
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject

/**
 * Reads the SMS inbox when the user asks for a scan. Only sender, text and date are queried;
 * messages from personal phone numbers are dropped here, before any text is looked at.
 */
class AndroidSmsInbox @Inject constructor(@ApplicationContext private val context: Context) : SmsInbox {

    override suspend fun messagesSince(since: Instant): List<SmsMessage> = withContext(Dispatchers.IO) {
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        val out = mutableListOf<SmsMessage>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            "${Telephony.Sms.DATE} >= ?",
            arrayOf(since.toEpochMilli().toString()),
            "${Telephony.Sms.DATE} ASC",
        )?.use { cursor ->
            val address = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val body = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val date = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (cursor.moveToNext() && out.size < MAX_MESSAGES) {
                val sender = cursor.getString(address) ?: continue
                if (BankDirectory.looksLikePhoneNumber(sender)) continue
                out += SmsMessage(sender, cursor.getString(body).orEmpty(), Instant.ofEpochMilli(cursor.getLong(date)))
            }
        }
        out
    }

    private companion object {
        const val MAX_MESSAGES = 20_000
    }
}
