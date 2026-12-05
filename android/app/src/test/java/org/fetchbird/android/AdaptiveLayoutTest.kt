package org.fetchbird.android

import org.fetchbird.android.ui.layout.FetchBirdWidthClass
import org.fetchbird.android.ui.layout.classifyWidthClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutTest {

    @Test
    fun classifiesPhoneTabletAndFoldableWidthBreakpoints() {
        assertEquals(FetchBirdWidthClass.COMPACT, classifyWidthClass(360))
        assertEquals(FetchBirdWidthClass.COMPACT, classifyWidthClass(599))
        assertEquals(FetchBirdWidthClass.MEDIUM, classifyWidthClass(600))
        assertEquals(FetchBirdWidthClass.MEDIUM, classifyWidthClass(839))
        assertEquals(FetchBirdWidthClass.EXPANDED, classifyWidthClass(840))
        assertEquals(FetchBirdWidthClass.EXPANDED, classifyWidthClass(1280))
    }

    @Test
    fun railAndTwoPaneFlagsMatchWidthClasses() {
        assertFalse(FetchBirdWidthClass.COMPACT.useNavigationRail)
        assertFalse(FetchBirdWidthClass.COMPACT.useTwoPaneDetail)

        assertTrue(FetchBirdWidthClass.MEDIUM.useNavigationRail)
        assertFalse(FetchBirdWidthClass.MEDIUM.useTwoPaneDetail)

        assertTrue(FetchBirdWidthClass.EXPANDED.useNavigationRail)
        assertTrue(FetchBirdWidthClass.EXPANDED.useTwoPaneDetail)
    }
}
