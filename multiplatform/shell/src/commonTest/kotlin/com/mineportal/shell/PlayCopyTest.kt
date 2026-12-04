package com.mineportal.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayCopyTest {
    @Test
    fun koreanHomeUsesTrialAndMulti() {
        val copy = PlayCopy.forLanguage("ko")
        assertEquals("체험하기", copy.trial)
        assertEquals("멀티", copy.multi)
        assertTrue(isKoreanTrialLabel(copy.trial))
    }

    @Test
    fun englishLabelsAreNotTheKoreanTrialLabel() {
        val copy = PlayCopy.forLanguage("en")
        assertEquals("Try it", copy.trial)
        assertFalse(isKoreanTrialLabel(copy.trial))
        assertFalse(copy.multi == PlayCopy.Korean.multi)
    }
}
