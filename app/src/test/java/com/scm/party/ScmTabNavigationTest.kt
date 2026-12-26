package com.scm.party

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScmTabNavigationTest {
    @Test fun swipeFollowsVisibleTabOrder() {
        val pages = mainNavigation()
        pages.zipWithNext().forEach { (left, right) ->
            assertEquals(right, adjacentMainPage(left, -100f))
            assertEquals(left, adjacentMainPage(right, 100f))
        }
        assertNull(adjacentMainPage(pages.first(), 100f))
        assertNull(adjacentMainPage(pages.last(), -100f))
    }

    @Test fun smallOrInvalidGesturesDoNotNavigate() {
        mainNavigation().forEach { page ->
            assertNull(adjacentMainPage(page, 71f))
            assertNull(adjacentMainPage(page, -71f))
            assertNull(adjacentMainPage(page, Float.NaN))
            assertNull(adjacentMainPage(page, Float.POSITIVE_INFINITY))
        }
        assertNull(adjacentMainPage(ScmPage.STAFF, -100f))
        assertNull(adjacentMainPage(ScmPage.PROFILE, 100f))
        assertNull(adjacentMainPage(ScmPage.NOTIFICATIONS, 100f))
    }
}
