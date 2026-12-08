package dev.kbd.dictionary

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceCorrectorTest {
    @Test fun replacesPhraseAndKeepsTrailingSpace() {
        val c = VoiceCorrector(listOf("дед лайн" to "дедлайн"), emptyList(), false)
        assertEquals("сегодня дедлайн ", c.apply("сегодня дед лайн "))
    }

    @Test fun longerRuleWins() {
        val c = VoiceCorrector(listOf("ватс" to "X", "ватс ап" to "WhatsApp"), emptyList(), false)
        assertEquals("напиши в WhatsApp", c.apply("напиши в ватс ап"))
    }

    @Test fun fuzzyUsesOwnWord() {
        val c = VoiceCorrector(emptyList(), listOf("дедлайн"), true)
        assertEquals("горит дедлайн", c.apply("горит дедлайм"))
    }

    @Test fun fuzzyOffByDefault() {
        val c = VoiceCorrector(emptyList(), listOf("дедлайн"), false)
        assertEquals("дедлайм", c.apply("дедлайм"))
    }

    @Test fun shortWordsAreNotTouched() {
        val c = VoiceCorrector(emptyList(), listOf("дом"), true)
        assertEquals("дым", c.apply("дым"))
    }
}
