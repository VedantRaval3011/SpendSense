package app.spendsense.capture

import app.spendsense.core.parser.capture.SmsInbox
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Inject
import javax.inject.Singleton

/** Only the full build can read SMS; the Play build has no SMS code or permission at all. */
@Module
@InstallIn(SingletonComponent::class)
abstract class CaptureModule {
    @BindsOptionalOf
    abstract fun smsInbox(): SmsInbox
}

/**
 * Work started by a broadcast or the listener must outlive the callback that started it, but
 * not the process. One app-wide scope, on a background thread.
 */
@Singleton
class CaptureScope @Inject constructor() : CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.IO)
