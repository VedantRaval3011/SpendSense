package app.spendsense.feature.settings

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsEntriesTest {

    @Test
    fun listsEverySectionFromTheSpecInOrder() {
        assertEquals(
            listOf("Accounts", "Categories", "Automation", "Import / export", "Security & privacy", "Preferences", "Backup"),
            defaultSettingsEntries().map { it.title },
        )
    }

    @Test
    fun unbuiltSectionsSayWhenTheyArrive() {
        assertTrue(defaultSettingsEntries().filter { it.onClick == null }.all { !it.availability.isNullOrBlank() })
    }

    @Test
    fun builtSectionsOpenWhenWired() {
        val entries = defaultSettingsEntries(onAccounts = {}, onCategories = {}, onAutomation = {}, onImport = {}, onSecurity = {}, onPreferences = {})
        val open = entries.filter { it.onClick != null }.map { it.title }
        assertEquals(listOf("Accounts", "Categories", "Automation", "Import / export", "Security & privacy", "Preferences"), open)
        assertTrue(entries.filter { it.onClick != null }.all { it.availability == null })
    }
}
