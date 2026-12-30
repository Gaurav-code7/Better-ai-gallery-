package com.localmind.app.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.localmind.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Outcome of attempting to load a Tts_gen ONNX model manifest.
 */
data class TtsLoadResult(
    val ok: Boolean,
    val sampleRateHz: Int,
    val error: String,
)

/**
 * Kotlin side of the Tts_gen native C++ TTS engine bridge (`libttsjni.so`).
 *
 * Uses `Tts_gen` (ONNX Runtime) with real-time `AudioTrack` PCM streaming when
 * a compatible `manifest.json` + voice profile are loaded. If the native TTS
 * library or model weights are not yet present on device, it falls back cleanly
 * to Android's system [TextToSpeech] so read-aloud works out of the box.
 */
class TtsEngine(private val context: Context) {

    companion object {
        private const val TAG = "localmind-tts"
        private const val TTS_OK = 0
        private const val PCM_CHUNK_SAMPLES = 1024

        @Volatile
        var loadError: String? = null
            private set

        init {
            loadError = if (BuildConfig.TTS_COMPILED) {
                try {
                    System.loadLibrary("ttsjni")
                    null
                } catch (t: Throwable) {
                    t.message ?: t.toString()
                }
            } else {
                "Built without Tts_gen native library (run scripts/fetch_tts_engine.sh)."
            }
        }

        /** Prepares LLM text for natural read-aloud speech. */
        fun cleanForSpeech(raw: String): String {
            if (raw.isBlank()) return ""
            return raw
                .replace(Regex("```[\\s\\S]*?```"), " code block omitted ")
                .replace(Regex("`([^`]*)`"), "$1")
                .replace(Regex("\\$\\$[\\s\\S]*?\\$\\$"), " equation ")
                .replace(Regex("\\\\\\[[\\s\\S]*?\\\\\\]"), " equation ")
                .replace(Regex("\\$([^$]+)\\$"), "$1")
                .replace(Regex("\\\\\\(([\\s\\S]*?)\\\\\\)"), "$1")
                .replace(Regex("[*_~#>]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handleLock = Any()

    @Volatile
    private var handle: Long = 0L

    @Volatile
    private var sampleRateHz: Int = 24000

    @Volatile
    private var voiceLoaded: Boolean = false

    @Volatile
    var activeManifestPath: String? = null
        private set

    @Volatile
    var activeVoiceId: String? = null
        private set

    @Volatile
    var activeMood: String = ""
        private set

    @Volatile
    var speed: Float = 1.0f

    private var audioTrack: AudioTrack? = null
    private var playbackJob: Job? = null
    private val speaking = AtomicBoolean(false)

    private val audioManager: AudioManager? =
        runCatching { context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
            .getOrNull()
    private val focusLock = Any()
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            -> stop()
        }
    }

    // System TextToSpeech fallback when Tts_gen native model weights aren't loaded.
    private var systemTts: TextToSpeech? = null
    private var systemTtsReady = false

    var onSpeakingChanged: ((Boolean) -> Unit)? = null

    val isNativeAvailable: Boolean get() = loadError == null
    val isNativeModelLoaded: Boolean get() = handle != 0L
    val isNativeVoiceReady: Boolean get() = handle != 0L && voiceLoaded
    val isSpeaking: Boolean get() = speaking.get()
    val usingBackendLabel: String
        get() = when {
            isNativeVoiceReady -> "Tts_gen (${activeVoiceId ?: "voice"}, ${sampleRateHz} Hz)"
            isNativeModelLoaded -> "Tts_gen (model loaded, no voice)"
            systemTtsReady -> "Android system TTS (fallback)"
            else -> "Unavailable"
        }

    // JNI methods registered in JNI_OnLoad (app/src/main/cpp/tts-jni.cpp)
    private external fun nativeInit(
        manifestPath: String,
        voicesDir: String,
        backendType: String,
        language: String,
        threads: Int,
        speed: Float,
    ): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeLastError(handle: Long): String
    private external fun nativeSampleRate(handle: Long): Int
    private external fun nativeLoadVoice(handle: Long, voiceId: String, mood: String?): Int
    private external fun nativePushStreamText(handle: Long, text: String): Int
    private external fun nativeFlushStream(handle: Long): Int
    private external fun nativePopAudioPcm(handle: Long, outBuffer: ShortArray, maxSamples: Int): Int
    private external fun nativeCancel(handle: Long): Int

    /** Scans the local Tts_gen voices directory for installed voice profiles. */
    fun listVoices(context: Context = this.context): List<String> = runCatching {
        val dir = File(context.filesDir, "tts_voices")
        if (!dir.exists() || !dir.isDirectory) return@runCatching emptyList()
        dir.listFiles()
            ?.mapNotNull { entry ->
                when {
                    entry.isDirectory -> entry.name
                    entry.isFile && (entry.extension.equals("json", true) ||
                        entry.extension.equals("onnx", true) ||
                        entry.extension.equals("bin", true) ||
                        entry.extension.equals("safetensors", true)) -> entry.nameWithoutExtension
                    else -> null
                }
            }
            ?.distinct()
            ?.sorted()
            .orEmpty()
    }.getOrDefault(emptyList())

    /** Returns installed Android system TTS voice names when fallback TTS is ready. */
    fun listSystemVoices(): List<String> = runCatching {
        if (!systemTtsReady) return@runCatching emptyList()
        systemTts?.voices
            ?.mapNotNull { it.name?.takeIf(String::isNotBlank) }
            ?.distinct()
            ?.sorted()
            .orEmpty()
    }.getOrDefault(emptyList())

    /** Supported Tts_gen voice mood presets. */
    fun listMoods(): List<String> = listOf("neutral", "calm", "cheerful", "serious", "whisper")

    /** Applies a specific Android system TTS voice by name (no-op if not found). */
    fun setSystemVoice(voiceName: String?) {
        if (!systemTtsReady || voiceName.isNullOrBlank()) return
        runCatching {
            val match = systemTts?.voices?.firstOrNull { it.name == voiceName }
            if (match != null) {
                systemTts?.voice = match
            }
        }
    }

    /** Prepares the optional Android system TTS fallback. */
    fun initFallback() {
        if (systemTts != null) return
        systemTts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                systemTts?.language = Locale.getDefault()
                systemTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = setSpeaking(true)
                    override fun onDone(utteranceId: String?) {
                        abandonAudioFocus()
                        setSpeaking(false)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        abandonAudioFocus()
                        setSpeaking(false)
                    }
                })
                systemTtsReady = true
            }
        }
    }

    /** Loads a Tts_gen `manifest.json` and prepares the native engine. */
    fun loadModel(
        manifestPath: String,
        voicesDir: String = File(context.filesDir, "tts_voices").apply { mkdirs() }.absolutePath,
        backendType: String = "auto",
        language: String = "auto",
        threads: Int = LlamaEngine.recommendedThreads(),
    ): TtsLoadResult {
        loadError?.let { return TtsLoadResult(false, 0, "Native TTS unavailable: $it") }
        stop()
        synchronized(handleLock) {
            if (handle != 0L) {
                nativeDestroy(handle)
                handle = 0L
            }
            voiceLoaded = false
            activeManifestPath = null
            activeVoiceId = null
            activeMood = ""

            val h = nativeInit(manifestPath, voicesDir, backendType, language, threads, speed)
            if (h == 0L) {
                val err = runCatching { nativeLastError(0L) }.getOrDefault("Failed to initialize TTS engine.")
                return TtsLoadResult(false, 0, err)
            }
            handle = h
            sampleRateHz = nativeSampleRate(h).coerceAtLeast(24000)
            activeManifestPath = manifestPath
            Log.i(TAG, "Loaded Tts_gen model from $manifestPath ($sampleRateHz Hz)")
            return TtsLoadResult(true, sampleRateHz, "")
        }
    }

    /** Loads a voice profile (and optional mood) inside the configured voices directory. */
    fun loadVoice(voiceId: String, mood: String? = null): Boolean {
        val normalizedMood = mood?.trim().orEmpty()
        val nativeMood = if (normalizedMood.isEmpty() || normalizedMood.equals("neutral", true)) {
            null
        } else {
            normalizedMood
        }
        synchronized(handleLock) {
            val h = handle
            if (h == 0L) return false
            val st = nativeLoadVoice(h, voiceId, nativeMood)
            voiceLoaded = (st == TTS_OK)
            activeVoiceId = if (voiceLoaded) voiceId else null
            activeMood = if (voiceLoaded) normalizedMood else ""
            if (!voiceLoaded) {
                Log.w(TAG, "loadVoice($voiceId) failed: ${nativeLastError(h)}")
            }
            return voiceLoaded
        }
    }

    /** Speaks a complete message immediately (interrupting any previous playback). */
    fun speak(text: String) {
        val clean = cleanForSpeech(text)
        if (clean.isEmpty()) return
        stop()

        if (!requestAudioFocus()) {
            Log.w(TAG, "Audio focus not granted; continuing cautiously")
        }

        if (isNativeVoiceReady) {
            ensurePlaybackLoop()
            val st = synchronized(handleLock) {
                if (handle != 0L) nativePushStreamText(handle, clean) else -1
            }
            if (st == TTS_OK) {
                synchronized(handleLock) {
                    if (handle != 0L) nativeFlushStream(handle)
                }
                return
            }
            Log.w(TAG, "Native speak failed ($st), falling back to system TTS")
        }

        if (systemTtsReady) {
            systemTts?.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
            systemTts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        } else {
            abandonAudioFocus()
        }
    }

    /** Pushes a streaming LLM token/chunk into Tts_gen's sentence accumulator. */
    fun pushStreamText(chunk: String) {
        if (chunk.isEmpty()) return
        if (!isNativeVoiceReady) return
        requestAudioFocus()
        ensurePlaybackLoop()
        synchronized(handleLock) {
            if (handle != 0L) nativePushStreamText(handle, chunk)
        }
    }

    /** Flushes trailing text in Tts_gen's streaming accumulator at end of reply. */
    fun flushStream() {
        if (!isNativeVoiceReady) return
        synchronized(handleLock) {
            if (handle != 0L) nativeFlushStream(handle)
        }
    }

    /** Immediately stops active synthesis and audio playback. */
    fun stop() {
        playbackJob?.cancel()
        playbackJob = null
        synchronized(handleLock) {
            if (handle != 0L) runCatching { nativeCancel(handle) }
        }
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
        }
        runCatching { systemTts?.stop() }
        abandonAudioFocus()
        setSpeaking(false)
    }

    /** Releases native handle, AudioTrack, coroutine scope, and fallback TTS. */
    fun release() {
        stop()
        abandonAudioFocus()
        scope.cancel()
        runCatching {
            audioTrack?.release()
            audioTrack = null
        }
        synchronized(handleLock) {
            if (handle != 0L) {
                nativeDestroy(handle)
                handle = 0L
            }
            voiceLoaded = false
            activeMood = ""
        }
        runCatching {
            systemTts?.shutdown()
            systemTts = null
            systemTtsReady = false
        }
    }

    private fun requestAudioFocus(): Boolean = synchronized(focusLock) {
        val am = audioManager ?: return true
        if (hasAudioFocus) return true
        val req = focusRequest ?: AudioFocusRequest.Builder(
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
            .also { focusRequest = it }
        val result = runCatching { am.requestAudioFocus(req) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        hasAudioFocus = (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        hasAudioFocus
    }

    private fun abandonAudioFocus() = synchronized(focusLock) {
        val req = focusRequest ?: return
        if (!hasAudioFocus) return
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
        hasAudioFocus = false
    }

    private fun ensurePlaybackLoop() {
        if (playbackJob?.isActive == true) return
        val sr = sampleRateHz.coerceAtLeast(24000)
        val minBuf = AudioTrack.getMinBufferSize(
            sr,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(PCM_CHUNK_SAMPLES * 4)

        val track = audioTrack?.takeIf { it.sampleRate == sr } ?: run {
            runCatching { audioTrack?.release() }
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
                .also { audioTrack = it }
        }

        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
            track.play()
        }

        playbackJob = scope.launch {
            val pcm = ShortArray(PCM_CHUNK_SAMPLES)
            var idlePolls = 0
            setSpeaking(true)
            try {
                while (isActive) {
                    val h = handle
                    if (h == 0L) break
                    val n = nativePopAudioPcm(h, pcm, pcm.size)
                    if (n > 0) {
                        idlePolls = 0
                        track.write(pcm, 0, n)
                    } else if (n < 0) {
                        Log.w(TAG, "nativePopAudioPcm returned error $n")
                        break
                    } else {
                        idlePolls++
                        // Stop polling after ~2.5s of silence to avoid burning battery.
                        if (idlePolls > 125) break
                        delay(20)
                    }
                }
            } finally {
                abandonAudioFocus()
                setSpeaking(false)
            }
        }
    }

    private fun setSpeaking(value: Boolean) {
        if (speaking.getAndSet(value) != value) {
            onSpeakingChanged?.invoke(value)
        }
    }
}
