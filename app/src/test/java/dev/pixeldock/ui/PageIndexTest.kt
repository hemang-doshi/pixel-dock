package dev.pixeldock.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PageIndexTest {
    @Test fun oldLightIndexMovesPastTheNewPage() {
        assertEquals(4, migratePageIndex(3))
        assertEquals(5, migratePageIndex(4))
        assertEquals(2, migratePageIndex(2))
        assertEquals(0, migratePageIndex(0))
    }
}
