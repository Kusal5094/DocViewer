package com.example.docviewer.ui.viewers

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Lightweight Android TextToSpeech wrapper so users with eyesight difficulties
 * can listen to Word documents, presentations, or spreadsheet cells aloud.
 */
class DocumentSpeaker(context: Context) {
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private var pendingText: String? = null

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts
                if (engine != null) {
                    val langResult = engine.setLanguage(Locale.getDefault())
                    if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                        engine.setLanguage(Locale.US)
                    }
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == LAST_CHUNK_ID) {
                                _isSpeaking.value = false
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            _isSpeaking.value = false
                        }
                    })
                    _isReady.value = true
                    pendingText?.let { text ->
                        pendingText = null
                        speak(text)
                    }
                }
            }
        }
    }

    fun speak(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val engine = tts ?: return
        if (!_isReady.value) {
            pendingText = cleaned
            return
        }
        engine.stop()

        // Android TTS has a ~4000 char per-utterance limit; split cleanly into sentences/chunks
        val chunks = splitIntoChunks(cleaned, maxChunkSize = 3000)
        _isSpeaking.value = true
        chunks.forEachIndexed { idx, chunk ->
            val mode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val id = if (idx == chunks.lastIndex) LAST_CHUNK_ID else "chunk_$idx"
            engine.speak(chunk, mode, null, id)
        }
    }

    fun stop() {
        pendingText = null
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun splitIntoChunks(text: String, maxChunkSize: Int): List<String> {
        if (text.length <= maxChunkSize) return listOf(text)
        val result = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var end = (start + maxChunkSize).coerceAtMost(text.length)
            if (end < text.length) {
                val sentenceBreak = text.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), startIndex = end)
                if (sentenceBreak > start + maxChunkSize / 2) {
                    end = sentenceBreak + 1
                }
            }
            val part = text.substring(start, end).trim()
            if (part.isNotEmpty()) result.add(part)
            start = end
        }
        return result
    }

    companion object {
        private const val LAST_CHUNK_ID = "docviewer_last_chunk"
    }
}
