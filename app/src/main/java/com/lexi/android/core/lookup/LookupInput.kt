package com.lexi.android.core.lookup

object LookupInput {
    const val MAX_TEXT_LENGTH = 5000

    enum class Kind(val action: String) {
        Word("查词"), Phrase("翻译"),
    }

    private val wordPattern = Regex("[a-z]+(?:[-'][a-z]+)*")
    private val phraseWords = Regex("(?:^|[^a-z0-9_'’-])[a-z]+(?:[-'’][a-z]+)*(?=$|[^a-z0-9_'’-])", RegexOption.IGNORE_CASE)

    fun normalize(input: String): String? {
        val value = input.replace("‘", "'").replace("’", "'")
            .trimStart { it.isWhitespace() || it in "'\"“”([{ " }
            .trimEnd { it.isWhitespace() || it in "'\"“”.,!?;:)]} " }
            .lowercase()
        return value.takeIf { it.length <= 64 && wordPattern.matches(it) }
    }

    fun classify(input: String): Kind? = when {
        normalize(input) != null -> Kind.Word
        phraseWords.findAll(input).take(2).count() == 2 -> Kind.Phrase
        else -> null
    }

    fun selectedText(text: CharSequence?, fromIndex: Int, toIndex: Int): String? {
        val value = text?.toString() ?: return null
        val start = minOf(fromIndex, toIndex)
        val end = maxOf(fromIndex, toIndex)
        if (start < 0 || end <= start || end > value.length) return null
        return value.substring(start, end).takeIf { it.isNotBlank() }
    }
}
