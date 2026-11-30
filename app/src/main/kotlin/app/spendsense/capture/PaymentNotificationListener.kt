package app.spendsense.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.spendsense.core.parser.NotificationMessage
import app.spendsense.core.parser.NotificationParser
import app.spendsense.core.parser.capture.CaptureProcessor
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/**
 * Receives payment confirmations from UPI apps once the user grants notification access.
 * Android delivers every notification to a listener; this one looks only at the package name
 * and returns at once for anything outside [NotificationParser.APPS], without reading its text.
 */
@AndroidEntryPoint
class PaymentNotificationListener : NotificationListenerService() {

    @Inject lateinit var capture: CaptureProcessor

    @Inject lateinit var scope: CaptureScope

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in NotificationParser.APPS) return
        val notification = sbn.notification ?: return
        // Group summaries repeat their children; ongoing ones are progress or media, not payments.
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 || sbn.isOngoing) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        if (title.isNullOrBlank() && text.isNullOrBlank()) return
        val message = NotificationMessage(sbn.packageName, title, text, Instant.ofEpochMilli(sbn.postTime))
        scope.launch { runCatching { capture.onNotification(message) } }
    }
}
