package com.nautymac.picostereo

/**
 * Turns a keyboard's unfinished words into text that can be sent right away.
 *
 * A keyboard holds the word it is working on (every Korean syllable, and English words too) as
 * "composing" text and hands it over only when the word ends. Whoever gets the text here, such as
 * a PC, has no place to show a word in the making, so the keys would seem dead. This sends the
 * word as it stands and, when the keyboard changes it, takes back only the part that changed.
 *
 * @param erase takes back that many characters
 * @param type sends new characters
 */
internal class LiveText(private val erase: (Int) -> Unit, private val type: (String) -> Unit) {
    /** The unfinished word as the other side has it now. */
    private var sent = ""

    fun compose(text: String) {
        var same = sent.commonPrefixWith(text).length
        if (same > 0 && sent[same - 1].isHighSurrogate()) same--
        val gone = sent.codePointCount(same, sent.length)
        if (gone > 0) erase(gone)
        if (same < text.length) type(text.substring(same))
        sent = text
    }

    fun commit(text: String) {
        compose(text)
        sent = ""
    }

    /** The word stands as it is. */
    fun finish() {
        sent = ""
    }
}
