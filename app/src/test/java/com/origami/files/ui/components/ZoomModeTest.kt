package com.origami.files.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomModeTest {
    @Test fun spreadsheetButtonsRespectPinchRangeAndTextKeepsItsOwnLimits() {
        val sheet = ZoomMode.SPREADSHEET
        assertEquals(2.2f, sheet.adjust(2f, increase = true), 0.001f)
        assertEquals(2.5f, sheet.adjust(2.4f, increase = true), 0.001f)
        assertEquals(0.5f, sheet.adjust(0.6f, increase = false), 0.001f)
        assertEquals(1.7f, ZoomMode.TEXT.adjust(1.7f, increase = true), 0.001f)
        assertEquals(0.75f, ZoomMode.TEXT.adjust(0.75f, increase = false), 0.001f)
    }
}
