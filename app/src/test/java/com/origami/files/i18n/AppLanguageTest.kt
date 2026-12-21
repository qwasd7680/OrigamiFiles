package com.origami.files.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLanguageTest {
    @Test
    fun parsesLanguageTagsWithExpectedFallbacks() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("   "))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("fr-FR"))

        assertEquals(AppLanguage.EN, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.EN, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.EN, AppLanguage.fromTag("EN-gb"))

        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromTag("zh"))
        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromTag("zh-CN"))
        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromTag("zh-Hans-CN"))

        assertEquals(AppLanguage.JA, AppLanguage.fromTag("ja"))
        assertEquals(AppLanguage.JA, AppLanguage.fromTag("ja-JP"))
    }

    @Test
    fun nativeDisplayNamesStayInScript() {
        assertNull(AppLanguage.SYSTEM.nativeName)
        assertEquals("简体中文", AppLanguage.ZH_CN.nativeName)
        assertEquals("English", AppLanguage.EN.nativeName)
        assertEquals("日本語", AppLanguage.JA.nativeName)
    }
}
