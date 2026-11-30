package com.scm.party

// All dimensions are usable dp, not physical pixels or device model names.
internal fun useSideNavigation(width: Int, height: Int): Boolean =
    width >= 720 || (width >= 560 && height < 480)
internal fun useRoundColumns(width: Int): Boolean = width >= 600
internal fun dialogWidth(width: Int, wide: Boolean): Int =
    (width - if (width >= 600) 48 else 24).coerceAtLeast(1).coerceAtMost(if (wide) 780 else 560)

internal fun useCompactPlaces(width: Int, fontScale: Float = 1f): Boolean = width >= 276 && fontScale <= 1.2f
internal fun placeCountLabel(count: Int): String = when {
    count < 0 -> "—"
    count == 0 -> "0 · Нет мест"
    else -> count.toString()
}
internal fun navLabel(page: ScmPage, pageCount: Int, width: Int): String =
    if (pageCount >= 5 && width < 400) when(page) {
        ScmPage.NOTIFICATIONS -> "Уведом."
        ScmPage.STAFF -> "Управл."
        else -> page.label
    } else page.label
internal fun hasParticipantActions(review: Boolean, transfer: Boolean, removal: Boolean): Boolean = review || transfer || removal
