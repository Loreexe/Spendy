package com.loreexe.spendy.ui.util

/** Regole del mazzo Conti per non rubare lo scroll verticale alla pagina (AND-FIN-06). */
object AccountDeckPolicy {
    const val MIN_SCROLL_HEIGHT_DP = 640f
    const val LARGE_FONT_SCALE = 1.2f

    fun needsPageScroll(maxHeightDp: Float, fontScale: Float): Boolean =
        maxHeightDp < MIN_SCROLL_HEIGHT_DP || fontScale > LARGE_FONT_SCALE

    /** Il gesto verticale sul mazzo è attivo solo con più conti e pagina non scorrevole. */
    fun deckGestureEnabled(accountCount: Int, needsScroll: Boolean): Boolean =
        accountCount > 1 && !needsScroll
}
