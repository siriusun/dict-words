package com.lexi.android.core.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import java.util.Locale

class PronunciationPlayer(context: Context) : AutoCloseable {
    private var textToSpeech: TextToSpeech? = null
    private var player: MediaPlayer? = null
    private var ready = false
    private var pendingWord: String? = null

    init {
        textToSpeech = TextToSpeech(context.applicationContext, ::onTextToSpeechInitialized)
    }

    private fun onTextToSpeechInitialized(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val language = textToSpeech?.setLanguage(Locale.US)
        ready = language == TextToSpeech.LANG_AVAILABLE || language == TextToSpeech.LANG_COUNTRY_AVAILABLE
        pendingWord?.let(::speak)
        pendingWord = null
    }

    fun play(word: String, audioUrl: String) {
        stopNetworkAudio()
        if (!audioUrl.startsWith("https://api.dictionaryapi.dev/") &&
            !audioUrl.startsWith("https://gstatic.com/") && !audioUrl.contains(".gstatic.com/")) {
            speak(word)
            return
        }
        val media = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            setOnPreparedListener { it.start() }
            setOnCompletionListener { if (player === it) stopNetworkAudio() }
            setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    stopNetworkAudio()
                    speak(word)
                }
                true
            }
        }
        player = media
        try {
            media.setDataSource(audioUrl)
            media.prepareAsync()
        } catch (_: Exception) {
            stopNetworkAudio()
            speak(word)
        }
    }

    private fun speak(word: String) {
        if (!ready) {
            pendingWord = word
            return
        }
        textToSpeech?.speak(word, TextToSpeech.QUEUE_FLUSH, null, "lexi-pronunciation")
    }

    private fun stopNetworkAudio() {
        player?.setOnPreparedListener(null)
        player?.setOnCompletionListener(null)
        player?.setOnErrorListener(null)
        player?.release()
        player = null
    }

    override fun close() {
        stopNetworkAudio()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
    }
}
