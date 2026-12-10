package com.lexi.android.core.lookup

object LookupInput {
    private val wordPattern = Regex("[a-z]+(?:[-'][a-z]+)*")
    private val phraseWords = Regex("(?:^|[^a-z0-9_'’-])[a-z]+(?:[-'’][a-z]+)*(?=$|[^a-z0-9_'’-])", RegexOption.IGNORE_CASE)

    fun normalize(input: String): String? {
        val value = input.replace("‘", "'").replace("’", "'")
            .trimStart { it.isWhitespace() || it in "'\"“”([{ " }
            .trimEnd { it.isWhitespace() || it in "'\"“”.,!?;:)]} " }
            .lowercase()
        return value.takeIf { it.length <= 64 && wordPattern.matches(it) }
    }

    fun wordCount(input: String) = phraseWords.findAll(input).count()

    fun selectedText(text: CharSequence?, fromIndex: Int, toIndex: Int): String? {
        val value = text?.toString() ?: return null
        val start = minOf(fromIndex, toIndex)
        val end = maxOf(fromIndex, toIndex)
        if (start < 0 || end <= start || end > value.length) return null
        return value.substring(start, end).takeIf { it.isNotBlank() }
    }
}
