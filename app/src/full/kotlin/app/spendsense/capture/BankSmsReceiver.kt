package app.spendsense.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import app.spendsense.core.parser.BankDirectory
import app.spendsense.core.parser.SmsMessage
import app.spendsense.core.parser.capture.CaptureProcessor
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/**
 * New SMS, delivered by Android while the user has granted RECEIVE_SMS. Multi-part messages are
 * joined; personal numbers are dropped before their text is read. Capture still checks the
 * user's switch, so revoking it in the app stops processing even while permission remains.
 */
@AndroidEntryPoint
class BankSmsReceiver : BroadcastReceiver() {

    @Inject lateinit var capture: CaptureProcessor

    @Inject lateinit var scope: CaptureScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val messages = parts.filterNotNull().groupBy { it.originatingAddress.orEmpty() }
            .filterKeys { it.isNotBlank() && !BankDirectory.looksLikePhoneNumber(it) }
            .map { (sender, list) ->
                SmsMessage(sender, list.joinToString("") { it.messageBody.orEmpty() }, Instant.ofEpochMilli(list.first().timestampMillis))
            }
        if (messages.isEmpty()) return
        val pending = goAsync()
        scope.launch {
            try {
                messages.forEach { runCatching { capture.onSms(it) } }
            } finally {
                pending.finish()
            }
        }
    }
}
