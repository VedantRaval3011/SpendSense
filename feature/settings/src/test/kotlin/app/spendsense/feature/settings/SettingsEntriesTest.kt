package app.spendsense.feature.settings

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsEntriesTest {

    @Test
    fun listsEverySectionFromTheSpecInOrder() {
        assertEquals(
            listOf("Accounts", "Categories", "Automation", "Import / export", "Security", "Preferences", "Backup"),
            defaultSettingsEntries().map { it.title },
        )
    }

    @Test
    fun unbuiltSectionsSayWhenTheyArrive() {
        assertTrue(defaultSettingsEntries().filter { it.onClick == null }.all { !it.availability.isNullOrBlank() })
    }
}
