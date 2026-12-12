package com.lexi.android.core.lookup

import org.junit.Assert.assertEquals
import org.junit.Test

class LookupInputTest {
    @Test fun normalizesWordsAndRoutesPhrasesWithoutChangingPhraseText() {
        assertEquals("don't", LookupInput.normalize(" “DON’T,” "))
        assertEquals("mother-in-law", LookupInput.normalize("(Mother-in-law.)"))
        assertEquals(null, LookupInput.normalize("hello world"))
        assertEquals(null, LookupInput.normalize("x".repeat(65)))
        assertEquals(LookupInput.Kind.Word, LookupInput.classify(" “DON’T,” "))
        assertEquals(LookupInput.Kind.Word, LookupInput.classify("(Mother-in-law.)"))
        assertEquals(LookupInput.Kind.Phrase, LookupInput.classify("hello world"))
        assertEquals(LookupInput.Kind.Phrase, LookupInput.classify("The weather\nis good today."))
        assertEquals(null, LookupInput.classify("你好，世界"))
        assertEquals(null, LookupInput.classify("123 !!!"))
    }

    @Test fun extractsOnlyValidSelectionRanges() {
        assertEquals("selected", LookupInput.selectedText("prefix selected suffix", 7, 15))
        assertEquals("selected", LookupInput.selectedText("prefix selected suffix", 15, 7))
        assertEquals(null, LookupInput.selectedText("text", 2, 2))
        assertEquals(null, LookupInput.selectedText("text", -1, 2))
        assertEquals(null, LookupInput.selectedText("text", 2, 9))
    }
}
