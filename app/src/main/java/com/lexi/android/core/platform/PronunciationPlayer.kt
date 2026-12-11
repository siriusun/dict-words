package com.lexi.android.core.platform

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class PronunciationPlayer(context: Context) : AutoCloseable {
    private var textToSpeech: TextToSpeech? = null
    private var ready = false
    private var pendingWord: String? = null

    init {
        textToSpeech = TextToSpeech(context.applicationContext, ::onTextToSpeechInitialized)
    }

    private fun onTextToSpeechInitialized(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val language = textToSpeech?.setLanguage(Locale.US) ?: return
        ready = language >= TextToSpeech.LANG_AVAILABLE
        val word = pendingWord
        pendingWord = null
        if (ready && word != null) play(word)
    }

    fun play(word: String) {
        if (!ready) {
            pendingWord = word
            return
        }
        textToSpeech?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "lexi-pronunciation")
    }

    override fun close() {
        pendingWord = null
        ready = false
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
    }
}
