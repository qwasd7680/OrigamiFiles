package com.origami.files

import com.origami.files.ui.theme.AppText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignTokensTest {
    @Test
    fun cjkLineHeightsApplyToBodyAndBelowOnly() {
        assertTrue(AppText.BODY.lineHeightFor(isCjk = true) > AppText.BODY.lineHeight)
        assertTrue(AppText.CAPTION2.lineHeightFor(isCjk = true) > AppText.CAPTION2.lineHeight)
        assertEquals(AppText.HEADLINE.lineHeight, AppText.HEADLINE.lineHeightFor(isCjk = true))
        assertEquals(AppText.BODY.lineHeight, AppText.BODY.lineHeightFor(isCjk = false))
    }
}
