package com.nova.driver.data

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Spoken prompts (voice guidance and chat read-aloud) through the phone's TextToSpeech engine.
 * Audio is tagged as navigation guidance, so it ducks music the way Maps does. The engine starts on
 * first use; anything said before it is ready is spoken as soon as it is.
 */
object Speech {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = mutableListOf<Pair<String, Boolean>>()
    private var counter = 0

    fun say(context: Context, text: String, flush: Boolean = true) {
        if (text.isBlank()) return
        val engine = tts ?: start(context)
        if (!ready) { pending += text to flush; return }
        speak(engine, text, flush)
    }

    /** The language the voice speaks: the driver's choice in Settings, else the phone's language. */
    fun locale(context: Context): Locale = when (NavPrefs.voiceLanguage(context)) {
        "en" -> Locale.ENGLISH
        "hi" -> Locale.forLanguageTag("hi-IN")
        "pa" -> Locale.forLanguageTag("pa-IN")
        "ta" -> Locale.forLanguageTag("ta-IN")
        "as" -> Locale.forLanguageTag("as-IN")
        else -> Locale.getDefault()
    }

    private val waiting = mutableListOf<(TextToSpeech?) -> Unit>()

    /**
     * Which of English, Hindi, Punjabi, Tamil and Assamese this phone's TextToSpeech can speak (voice data installed),
     * for the Settings choice. Starts the engine if needed; [onResult] runs on the main thread.
     */
    fun availableLanguages(context: Context, onResult: (Set<String>) -> Unit) {
        val check: (TextToSpeech?) -> Unit = { engine ->
            val found = if (engine == null) emptySet() else
                mapOf(
                    "en" to Locale.ENGLISH, "hi" to Locale.forLanguageTag("hi-IN"), "pa" to Locale.forLanguageTag("pa-IN"),
                    "ta" to Locale.forLanguageTag("ta-IN"), "as" to Locale.forLanguageTag("as-IN"),
                )
                    .filterValues { runCatching { engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false) }.keys
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(found) }
        }
        val engine = tts
        if (engine != null && ready) check(engine) else { waiting += check; if (engine == null) start(context) }
    }

    /** Applies a changed language at once (Settings). */
    fun applyLanguage(context: Context) { tts?.takeIf { ready }?.let { setLanguage(it, context) } }

    private fun setLanguage(engine: TextToSpeech, context: Context) {
        val wanted = locale(context)
        engine.language = if (engine.isLanguageAvailable(wanted) >= TextToSpeech.LANG_AVAILABLE) wanted else Locale.getDefault()
    }

    fun stop() { tts?.stop() }

    private fun start(context: Context): TextToSpeech {
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS) {
                tts = null; pending.clear()
                waiting.toList().also { waiting.clear() }.forEach { it(null) }
                return@TextToSpeech
            }
            setLanguage(engine, context)
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            ready = true
            waiting.toList().also { waiting.clear() }.forEach { it(engine) }
            pending.toList().also { pending.clear() }.forEach { (t, f) -> speak(engine, t, f) }
        }
        tts = engine
        return engine
    }

    private fun speak(engine: TextToSpeech, text: String, flush: Boolean) {
        val clipped = text.take(TextToSpeech.getMaxSpeechInputLength() - 1)
        engine.speak(clipped, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "nova-${counter++}")
    }
}
