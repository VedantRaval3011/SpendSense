package app.spendsense.core.ui.component

import app.spendsense.core.domain.model.DefaultCategories
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CategoryIconsTest {

    @Test
    fun everySeededIconMapsToAPickerIcon() {
        DefaultCategories.all.forEach { assertNotNull(CategoryIcons.normalise(it.iconKey), "${it.key} uses ${it.iconKey}") }
    }

    @Test
    fun keysAreUniqueAndUnknownKeysHaveNoIcon() {
        assertEquals(CategoryIcons.keys.size, CategoryIcons.keys.toSet().size)
        assertEquals("home", CategoryIcons.normalise("home"))
        assertNull(CategoryIcons.normalise("no_such_icon"))
    }
}
