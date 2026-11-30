package app.spendsense.capture

import app.spendsense.core.parser.capture.SmsInbox
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class SmsCaptureModule {
    @Binds
    abstract fun smsInbox(impl: AndroidSmsInbox): SmsInbox
}
