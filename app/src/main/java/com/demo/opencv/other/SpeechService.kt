package com.demo.opencv.other

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Base64
import android.util.Log
import com.demo.opencv.AI.BolnaCatalog
import com.demo.opencv.UserDataManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import android.media.AudioManager as SystemAudio

/**
 * The phone's one voice in the room. Every screen speaks through it, so two sentences never play over
 * each other: a new sentence replaces the one being said.
 *
 * Order of preference for each sentence:
 * 1. Sarvam bulbul:v3 audio already in the cache (instant, works offline).
 * 2. Sarvam bulbul:v3 fetched now, when a Sarvam key is set and the phone is online; then cached.
 * 3. The best installed on-device voice for Indian English or Hindi, slightly slowed for clarity.
 *
 * While the patient rests ([quiet]), only [Priority.ALERT] is spoken.
 */
class SpeechService private constructor(context: Context) {

    enum class Priority { PROMPT, NORMAL, ALERT }

    private val app: Context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val system = app.getSystemService(Context.AUDIO_SERVICE) as SystemAudio
    private val speechAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(SystemAudio.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(speechAttributes)
        .build()

    private val fetcher = Executors.newSingleThreadExecutor()
    private val prefetcher = Executors.newSingleThreadExecutor()
    private val generation = AtomicLong()
    private val utteranceIds = AtomicInteger()
    private val cacheDir = File(app.filesDir, "tts_cache").apply { mkdirs() }

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private val pending = ArrayList<Pair<String, Locale>>()
    // Hinglish utterance id -> its text, re-spoken in Indian English if the Hindi voice fails offline
    private val romanFallback = ConcurrentHashMap<String, String>()
    private var player: MediaPlayer? = null

    @Volatile var defaultLanguage: String = "English"

    /** True while the patient rests: everything but alerts is dropped. */
    @Volatile var quiet: Boolean = false

    init {
        tts = TextToSpeech(app) { status ->
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null) {
                Log.w(TAG, "on-device TTS failed to start ($status)")
                return@TextToSpeech
            }
            engine.setAudioAttributes(speechAttributes)
            engine.setSpeechRate(DEVICE_RATE)
            engine.setPitch(1.0f)
            engine.setOnUtteranceProgressListener(progress)
            applyVoice(INDIAN_ENGLISH)
            ttsReady = true
            synchronized(pending) {
                for ((text, locale) in pending) speakOnDevice(text, locale, TextToSpeech.QUEUE_ADD)
                pending.clear()
            }
        }
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String?) {}
        override fun onDone(id: String?) { id?.let { romanFallback.remove(it) }; abandonFocus() }
        override fun onStop(id: String?, interrupted: Boolean) { id?.let { romanFallback.remove(it) }; abandonFocus() }
        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) = onError(id, TextToSpeech.ERROR)
        override fun onError(id: String?, errorCode: Int) {
            val text = id?.let { romanFallback.remove(it) } ?: return
            Log.w(TAG, "Hindi voice failed ($errorCode), speaking in Indian English")
            speakOnDevice(text, INDIAN_ENGLISH, TextToSpeech.QUEUE_ADD)
        }
    }

    /** [language] is "Hinglish", "English", or null for the app language. */
    @JvmOverloads
    fun speak(text: String?, language: String? = null, priority: Priority = Priority.NORMAL) {
        val clean = SpeechText.shape(text) ?: return
        if (quiet && priority != Priority.ALERT) {
            Log.i(TAG, "resting, not spoken: $clean")
            return
        }
        val lang = language ?: defaultLanguage
        val locale = if (HINGLISH == lang) HINDI else INDIAN_ENGLISH
        val gen = generation.incrementAndGet()
        stopPlayback()
        val cached = cacheFile(clean, locale)
        if (cached != null && cached.exists()) {
            play(cached, gen, clean, locale)
            return
        }
        val key = sarvamKey()
        if (key.isEmpty() || !NetworkUtils.isOnline(app)) {
            speakOnDevice(clean, locale, TextToSpeech.QUEUE_FLUSH)
            return
        }
        fetcher.execute {
            val file = cacheFile(clean, locale)
            val ok = file != null && fetchSarvam(clean, locale, key, file)
            if (generation.get() != gen) return@execute // a newer sentence has started
            if (ok) play(file!!, gen, clean, locale) else speakOnDevice(clean, locale, TextToSpeech.QUEUE_FLUSH)
        }
    }

    fun stop() {
        generation.incrementAndGet()
        stopPlayback()
    }

    fun isReady(): Boolean = ttsReady

    /**
     * Fetches Sarvam audio for sentences that will be said often (Quick chat, yes/no, prompts) so they play
     * instantly and offline later. Runs only on an unmetered network, one request at a time.
     */
    fun prefetch(sentences: List<Pair<String, String?>>) {
        if (sentences.isEmpty() || sarvamKey().isEmpty()) return
        prefetcher.execute {
            for ((text, language) in sentences) {
                if (!onUnmeteredNetwork()) return@execute
                val clean = SpeechText.shape(text) ?: continue
                val locale = if (HINGLISH == (language ?: defaultLanguage)) HINDI else INDIAN_ENGLISH
                val file = cacheFile(clean, locale) ?: continue
                if (file.exists()) continue
                fetchSarvam(clean, locale, sarvamKey(), file)
            }
            prune()
        }
    }

    // ---------------------------------------------------------------- on-device

    private fun speakOnDevice(text: String, locale: Locale, queueMode: Int) {
        val engine = tts
        if (!ttsReady || engine == null) {
            synchronized(pending) { pending.add(text to locale) }
            return
        }
        val id = "vakyam-" + utteranceIds.incrementAndGet()
        if (locale == HINDI) {
            if (applyVoice(HINDI)) romanFallback[id] = text else if (!applyVoice(INDIAN_ENGLISH)) applyVoice(Locale.US)
        } else if (!applyVoice(INDIAN_ENGLISH)) {
            applyVoice(Locale.US)
        }
        requestFocus()
        engine.speak(text, queueMode, null, id)
    }

    /** False when the engine has no voice for [locale]; the previous voice is then left in place. */
    private fun applyVoice(locale: Locale): Boolean {
        val engine = tts ?: return false
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(TAG, "no on-device voice for $locale ($result)")
            return false
        }
        bestInstalledVoice(locale)?.let { if (it != engine.voice) engine.voice = it }
        return true
    }

    /** setLanguage can pick a network or low quality voice even when a better installed one exists. */
    private fun bestInstalledVoice(locale: Locale): Voice? {
        val voices = try { tts?.voices } catch (e: RuntimeException) { null } ?: return null
        return voices
            .filter { it.locale?.language == locale.language && it.locale?.country == locale.country }
            .filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .maxWithOrNull(compareBy<Voice>({ it.quality }, { -it.latency }))
    }

    /** True when the phone has a high quality installed voice for [hindi] or Indian English; Settings mentions it. */
    fun hasGoodDeviceVoice(hindi: Boolean): Boolean {
        val v = bestInstalledVoice(if (hindi) HINDI else INDIAN_ENGLISH) ?: return false
        return v.quality >= Voice.QUALITY_HIGH
    }

    // ---------------------------------------------------------------- Sarvam

    private fun sarvamKey(): String = (app as? UserDataManager)?.effectiveSarvamApiKey?.trim().orEmpty()

    private fun speaker(): String = BolnaCatalog.voice((app as? UserDataManager)?.bolnaVoiceId).id

    private fun cacheFile(text: String, locale: Locale): File? = try {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest("${BolnaCatalog.SARVAM_TTS_MODEL}|${speaker()}|${locale.toLanguageTag()}|$SARVAM_PACE|$text".toByteArray())
        File(cacheDir, digest.joinToString("") { "%02x".format(it) } + ".wav")
    } catch (e: Exception) {
        null
    }

    /** Writes the audio to [into]; false on any failure. Falls back to the plain request if Bolna's extras are refused. */
    private fun fetchSarvam(text: String, locale: Locale, key: String, into: File): Boolean {
        val target = locale.toLanguageTag()
        val tuned = JSONObject()
            .put("inputs", JSONArray().put(text))
            .put("target_language_code", target)
            .put("speaker", speaker())
            .put("model", BolnaCatalog.SARVAM_TTS_MODEL)
            .put("pace", SARVAM_PACE)
            .put("speech_sample_rate", 24000)
        val plain = JSONObject()
            .put("inputs", JSONArray().put(text))
            .put("target_language_code", target)
            .put("speaker", speaker())
            .put("model", BolnaCatalog.SARVAM_TTS_MODEL)
        for (payload in listOf(tuned, plain)) {
            val code = postSarvam(payload, key, into)
            if (code in 200..299) return true
            if (code !in 400..499) return false // network or server trouble: a smaller request will not help
        }
        return false
    }

    private fun postSarvam(payload: JSONObject, key: String, into: File): Int {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(SARVAM_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4_000
                readTimeout = 8_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("api-subscription-key", key)
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "Sarvam TTS HTTP $code")
                return code
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val audio = JSONObject(body).optJSONArray("audios")?.optString(0).orEmpty()
            if (audio.isEmpty()) return 0
            val tmp = File(into.parentFile, into.name + ".part")
            tmp.writeBytes(Base64.decode(audio, Base64.DEFAULT))
            if (!tmp.renameTo(into)) return 0
            code
        } catch (e: Exception) {
            Log.w(TAG, "Sarvam TTS failed: ${e.message}")
            0
        } finally {
            conn?.disconnect()
        }
    }

    private fun prune() {
        val files = cacheDir.listFiles { f -> f.name.endsWith(".wav") } ?: return
        if (files.size <= MAX_CACHED) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_CACHED).forEach { it.delete() }
    }

    private fun onUnmeteredNetwork(): Boolean {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return NetworkUtils.isOnline(app) && !cm.isActiveNetworkMetered
    }

    // ---------------------------------------------------------------- playback

    private fun play(file: File, gen: Long, text: String, locale: Locale) = main.post {
        if (generation.get() != gen) return@post
        stopPlayback()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(speechAttributes)
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { done(it) }
            mp.setOnErrorListener { p, _, _ -> done(p); true }
            mp.prepare()
            requestFocus()
            mp.start()
            player = mp
            file.setLastModified(System.currentTimeMillis())
        } catch (e: Exception) {
            Log.w(TAG, "cached audio failed, using the device voice", e)
            mp.release()
            file.delete()
            speakOnDevice(text, locale, TextToSpeech.QUEUE_FLUSH)
        }
    }

    private fun done(mp: MediaPlayer) {
        if (player === mp) player = null
        mp.release()
        abandonFocus()
    }

    private fun stopPlayback() {
        main.post {
            player?.let { runCatching { it.stop() }; it.release() }
            player = null
        }
        tts?.stop()
    }

    private fun requestFocus() { runCatching { system.requestAudioFocus(focusRequest) } }
    private fun abandonFocus() { runCatching { system.abandonAudioFocusRequest(focusRequest) } }

    companion object {
        private const val TAG = "SpeechService"
        private const val SARVAM_URL = "https://api.sarvam.ai/text-to-speech"
        private const val SARVAM_PACE = 0.95
        private const val DEVICE_RATE = 0.92f
        private const val MAX_CACHED = 400
        private const val HINGLISH = "Hinglish"
        private val HINDI = Locale("hi", "IN")
        private val INDIAN_ENGLISH = Locale("en", "IN")

        @Volatile private var instance: SpeechService? = null

        @JvmStatic
        fun get(context: Context): SpeechService =
            instance ?: synchronized(this) { instance ?: SpeechService(context).also { instance = it } }
    }
}

object SpeechText {
    private val llmPrefix = Regex("^LLM( \\(Hinglish\\))?:\\s*")
    private val markup = Regex("[\"“”*`_]")
    private val ellipsis = Regex("\\s*(\\.{2,}|…)\\s*")
    private val ampersand = Regex("\\s*&\\s*")
    private val spaces = Regex("\\s+")

    /** Null when there is nothing worth saying. Gives the voice clean punctuation to pause on. */
    @JvmStatic
    fun shape(text: String?): String? {
        var s = text?.trim().orEmpty()
        if (s.isEmpty() || s.equals("Generating...", ignoreCase = true)) return null
        s = s.replace(llmPrefix, "")
            .replace(markup, "")
            .replace(ellipsis, ", ")
            .replace(ampersand, " and ")
            .replace(spaces, " ")
            .trim()
            .trimEnd(',', ' ')
        if (s.isEmpty()) return null
        if (s.last().isLetterOrDigit()) s += "."
        return s
    }
}
