package org.fetchbird.android.ui.layout

import androidx.compose.runtime.Immutable

@Immutable
enum class FetchBirdWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED;

    val useNavigationRail: Boolean
        get() = this != COMPACT

    val useTwoPaneDetail: Boolean
        get() = this == EXPANDED
}

/**
 * Window width breakpoints following Material 3 adaptive guidance:
 * - Compact: < 600dp (phones in portrait)
 * - Medium: 600dp..839dp (small tablets, unfolded foldables)
 * - Expanded: >= 840dp (tablets, desktops, wide foldables)
 */
fun classifyWidthClass(widthDp: Int): FetchBirdWidthClass = when {
    widthDp >= 840 -> FetchBirdWidthClass.EXPANDED
    widthDp >= 600 -> FetchBirdWidthClass.MEDIUM
    else -> FetchBirdWidthClass.COMPACT
}
