package com.nautymac.picostereo

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTextTest {
    /** What the PC would show. */
    private val pc = StringBuilder()
    private val sent = mutableListOf<String>()

    private val live =
        LiveText(
            erase = { count ->
                sent += "-$count"
                pc.setLength(pc.offsetByCodePoints(pc.length, -count))
            },
            type = { text ->
                sent += text
                pc.append(text)
            },
        )

    @Test
    fun englishWordGrowsLetterByLetter() {
        for (word in listOf("a", "as", "asd")) live.compose(word)
        assertEquals("asd", pc.toString())
        assertEquals(listOf("a", "s", "d"), sent)
        live.commit("asd ")
        assertEquals("asd ", pc.toString())
    }

    @Test
    fun koreanSyllablesAreRebuiltInPlace() {
        for (step in listOf("ㅎ", "하", "한")) live.compose(step)
        live.commit("한")
        for (step in listOf("ㄱ", "그", "글")) live.compose(step)
        live.commit("글")
        assertEquals("한글", pc.toString())
        assertEquals(listOf("ㅎ", "-1", "하", "-1", "한", "ㄱ", "-1", "그", "-1", "글"), sent)
    }

    /** "한" turns into "하" + "나" when a vowel follows. */
    @Test
    fun koreanFinalConsonantMovesOn() {
        live.compose("한")
        live.commit("하")
        live.compose("나")
        assertEquals("하나", pc.toString())
    }

    @Test
    fun deletingInsideTheWord() {
        live.compose("한")
        live.compose("하")
        live.compose("ㅎ")
        live.commit("")
        assertEquals("", pc.toString())
    }

    @Test
    fun correctionReplacesOnlyWhatDiffers() {
        live.compose("teh")
        live.commit("the ")
        assertEquals("the ", pc.toString())
        assertEquals(listOf("teh", "-2", "he "), sent)
    }

    @Test
    fun finishedWordIsLeftAlone() {
        live.compose("abc")
        live.finish()
        live.commit("d")
        assertEquals("abcd", pc.toString())
    }

    @Test
    fun emojiCountsAsOneCharacter() {
        live.compose("\uD83D\uDE00")
        live.compose("\uD83D\uDE01")
        assertEquals("\uD83D\uDE01", pc.toString())
        assertEquals("-1", sent[1])
    }
}
