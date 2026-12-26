package com.origami.files

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.origami.files.ui.theme.AppCorner
import com.origami.files.ui.theme.AppSpacing
import com.origami.files.ui.theme.AppText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DesignTokensTest {
    @Test
    fun nestedCornersFollowConcentricFormula() {
        // Card 34 - padding 18 == block 16 (MD)
        assertEquals(AppCorner.MD, AppCorner.CARD - 18.dp)
        // Grouped list 26 - padding 16 ≈ badge(40) = 10.8
        assertTrue(abs((AppCorner.LIST_GROUP - 16.dp).value - AppCorner.badgeCornerFor(40.dp).value) < 1.0f)
        // Floating nav 62/2 (31) - padding 4 == 27
        assertEquals(27.dp, (62.dp / 2f) - 4.dp)
    }

    @Test
    fun cardPaddingIsUnifiedAcrossAllBreakpoints() {
        val expected = PaddingValues(18.dp)
        assertEquals(expected, AppSpacing.forWidth(360.dp).largeCardPadding)
        assertEquals(expected, AppSpacing.forWidth(720.dp).largeCardPadding)
        assertEquals(expected, AppSpacing.forWidth(1200.dp).largeCardPadding)
    }

    @Test
    fun cjkLineHeightsApplyToBodyAndBelowOnly() {
        assertEquals(24.sp, AppText.BODY.lineHeightFor(isCjk = true))
        assertEquals(22.sp, AppText.CALLOUT.lineHeightFor(isCjk = true))
        assertEquals(21.sp, AppText.SUBHEADLINE.lineHeightFor(isCjk = true))
        assertEquals(18.sp, AppText.FOOTNOTE.lineHeightFor(isCjk = true))
        assertEquals(17.sp, AppText.CAPTION1.lineHeightFor(isCjk = true))
        assertEquals(15.sp, AppText.CAPTION2.lineHeightFor(isCjk = true))

        // Titles stay unchanged for CJK
        assertEquals(AppText.HEADLINE.lineHeight, AppText.HEADLINE.lineHeightFor(isCjk = true))
        assertEquals(AppText.TITLE2.lineHeight, AppText.TITLE2.lineHeightFor(isCjk = true))
        assertEquals(AppText.LARGE_TITLE.lineHeight, AppText.LARGE_TITLE.lineHeightFor(isCjk = true))

        // Latin keeps table line heights
        assertEquals(22.sp, AppText.BODY.lineHeightFor(isCjk = false))
        assertEquals(20.sp, AppText.SUBHEADLINE.lineHeightFor(isCjk = false))
        assertEquals(13.sp, AppText.CAPTION2.lineHeightFor(isCjk = false))
    }
}
