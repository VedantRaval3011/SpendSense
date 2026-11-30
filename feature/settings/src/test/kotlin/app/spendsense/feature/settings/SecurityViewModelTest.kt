package app.spendsense.feature.settings

import app.spendsense.core.domain.repository.DataEraser
import app.spendsense.core.testing.FakeUserPreferencesRepository
import app.spendsense.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SecurityViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private class FakeEraser(val fail: Boolean = false) : DataEraser {
        var calls = 0
        override suspend fun eraseEverything() {
            calls++
            if (fail) error("disk")
        }
    }

    private val prefs = FakeUserPreferencesRepository()

    @Test
    fun eraseNeedsTheExactWord() = runTest(UnconfinedTestDispatcher()) {
        val eraser = FakeEraser()
        val vm = SecurityViewModel(prefs, eraser)
        vm.eraseEverything("delete")
        vm.eraseEverything("DELET")
        assertEquals(0, eraser.calls)
        vm.eraseEverything(" DELETE ")
        assertEquals(1, eraser.calls)
        assertEquals(EraseState.Erased, vm.eraseState.value)
    }

    @Test
    fun aFailedEraseSaysSo() = runTest(UnconfinedTestDispatcher()) {
        val vm = SecurityViewModel(prefs, FakeEraser(fail = true))
        vm.eraseEverything("DELETE")
        assertIs<EraseState.Failed>(vm.eraseState.value)
    }

    @Test
    fun lockSettingsAreSaved() = runTest(UnconfinedTestDispatcher()) {
        val vm = SecurityViewModel(prefs, FakeEraser())
        vm.setLockEnabled(true)
        vm.setTimeout(300)
        vm.setBlockScreenshots(true)
        val saved = prefs.preferences.first()
        assertTrue(saved.appLockEnabled)
        assertEquals(300, saved.lockTimeoutSeconds)
        assertTrue(saved.blockScreenshots)
    }
}
