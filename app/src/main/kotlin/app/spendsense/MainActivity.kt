package app.spendsense

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.spendsense.core.domain.repository.UserPreferencesRepository
import app.spendsense.core.ui.security.AppLockBridge
import app.spendsense.core.ui.security.DeviceAuth
import app.spendsense.core.ui.security.LockScreen
import app.spendsense.core.ui.theme.SpendSenseTheme
import app.spendsense.navigation.SpendSenseApp
import app.spendsense.security.AppLockController
import app.spendsense.security.LockState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/** FragmentActivity (not just ComponentActivity) because the system unlock prompt needs it. */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var lock: AppLockController

    @Inject lateinit var preferences: UserPreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AppLockBridge.onLeavingOnPurpose = lock::leavingOnPurpose
        AppLockBridge.onStayed = lock::stayed

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                preferences.preferences.collect { prefs ->
                    // Screenshots stay possible unless the user blocks them: they're how problems get reported.
                    if (prefs.blockScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    // With the lock on, the recent-apps preview is blank (Android 13+).
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!prefs.appLockEnabled)
                }
            }
        }

        setContent {
            SpendSenseTheme {
                val state by lock.lockState.collectAsStateWithLifecycle()
                var message by remember { mutableStateOf<String?>(null) }
                Box {
                    // The app stays composed under the lock so unlocking returns to the same screen;
                    // while locked it is covered and hidden from screen readers.
                    if (state != LockState.CHECKING) {
                        Box(if (state == LockState.LOCKED) Modifier.clearAndSetSemantics { } else Modifier) { SpendSenseApp() }
                    }
                    if (state == LockState.LOCKED) {
                        LockScreen(message) { unlock { message = it } }
                        // Ask straight away each time the app locks.
                        LaunchedEffect(Unit) { unlock { message = it } }
                    }
                }
            }
        }
    }

    private fun unlock(onMessage: (String?) -> Unit) {
        DeviceAuth.authenticate(this, "Unlock SpendSense") { result ->
            when (result) {
                DeviceAuth.Result.Success -> {
                    onMessage(null)
                    lock.unlocked()
                }
                DeviceAuth.Result.Cancelled -> onMessage(null)
                is DeviceAuth.Result.Failed -> onMessage(result.message)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lock.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) lock.onBackground()
    }
}
