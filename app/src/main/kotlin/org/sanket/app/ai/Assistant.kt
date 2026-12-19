package org.sanket.app.ai

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.sanket.app.BuildConfig
import org.sanket.core.ai.AiReply
import org.sanket.core.ai.Prompt
import java.io.File
import java.io.IOException

/** Everything the model gets: from opening the confirm screen to having suggestions. */
private const val LIMIT_MS = 8_000L

enum class AiState { NOT_IN_APP, OFF, NOT_LOADED, PREPARING, READY, FAILED }

/** How the last run went, for the team's test record. */
data class AiRun(val millis: Long, val memoryMb: Int, val valid: Boolean, val chip: String, val answer: String?)

/**
 * Runs Gemma on this phone with LiteRT-LM. It is loaded only while someone is describing an SOS,
 * and released afterwards, so a phone that is only relaying does not hold it in memory. Nothing it
 * says is used unless it passes [AiReply.parse], and even then only as suggestions.
 */
class Assistant(private val context: Context, private val scope: CoroutineScope) {
    private val preferences = context.getSharedPreferences("choices", Context.MODE_PRIVATE)
    private val inApp = runCatching { context.assets.openFd(BuildConfig.AI_MODEL).use { it.length } }.getOrNull()
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loading: Job? = null
    private var chip = "CPU"

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<AiState> = _state.asStateFlow()

    private val _lastRun = MutableStateFlow<AiRun?>(null)
    val lastRun: StateFlow<AiRun?> = _lastRun.asStateFlow()

    val isEnabled get() = preferences.getBoolean(ENABLED, true)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(ENABLED, enabled).apply()
        if (!enabled) release()
        _state.value = initialState()
    }

    /** Starts loading in the background, so it is likely ready by the time the person confirms. */
    fun warmUp() {
        if (inApp == null || !isEnabled || engine != null || loading?.isActive == true) return
        loading = scope.launch(Dispatchers.IO) { load() }
    }

    /** Null if the model is off, missing, too slow or says anything outside the format. */
    suspend fun suggest(text: String): AiReply? {
        if (inApp == null || !isEnabled || text.isBlank()) return null
        warmUp()
        val start = SystemClock.elapsedRealtime()
        return withTimeoutOrNull(LIMIT_MS) {
            loading?.join()
            val ready = engine ?: return@withTimeoutOrNull null
            mutex.withLock { ask(ready, text, start) }
        }
    }

    /** Frees the memory. Called when the person leaves the SOS screens. */
    fun release() {
        loading?.cancel()
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                engine?.close()
                engine = null
            }
            if (_state.value == AiState.READY) _state.value = AiState.NOT_LOADED
        }
    }

    private suspend fun ask(ready: Engine, text: String, start: Long): AiReply? = withContext(Dispatchers.IO) {
        val conversation = ready.createConversation(config())
        val answer = async {
            try {
                conversation.sendMessage(Prompt.build(text)).contents.contents
                    .filterIsInstance<Content.Text>().joinToString("") { it.text }
            } finally {
                conversation.close()
            }
        }
        try {
            val reply = answer.await()
            val parsed = AiReply.parse(reply)
            if (parsed == null) Log.i("Sanket", "AI reply dropped: $reply")
            record(start, parsed != null, reply)
            parsed
        } catch (e: Exception) {
            conversation.cancelProcess()
            record(start, false, null)
            throw e
        }
    }

    private suspend fun load() = mutex.withLock {
        if (engine != null) return@withLock
        _state.value = AiState.PREPARING
        val start = SystemClock.elapsedRealtime()
        try {
            val file = copyOut()
            engine = start(file)
            Log.i("Sanket", "AI model loaded on $chip in ${SystemClock.elapsedRealtime() - start} ms")
            // The first question after loading is slow. Ask a tiny one now, while the person is still
            // typing or speaking, so that their real question gets a quick answer.
            engine?.createConversation(config(maxTokens = 4))?.use { it.sendMessage("Hi") }
            Log.i("Sanket", "AI model warmed up in ${SystemClock.elapsedRealtime() - start} ms")
            _state.value = AiState.READY
        } catch (e: Exception) {
            Log.e("Sanket", "Could not load the AI model", e)
            _state.value = AiState.FAILED
        }
    }

    /**
     * Tries the phone's graphics chip first, which is often much faster, and falls back to the main
     * processor. A graphics driver can crash the whole app, so the attempt is written down first:
     * if the app dies during it, the next start knows and uses the main processor.
     */
    private fun start(file: File): Engine {
        val gpu = preferences.getString(GPU, null)
        if (gpu == null || gpu == GPU_WORKS) {
            preferences.edit().putString(GPU, GPU_TRYING).commit()
            try {
                return Engine(EngineConfig(modelPath = file.path, backend = Backend.GPU(), cacheDir = context.cacheDir.path))
                    .also { it.initialize() }
                    .also {
                        preferences.edit().putString(GPU, GPU_WORKS).apply()
                        chip = "GPU"
                    }
            } catch (e: Exception) {
                Log.w("Sanket", "The graphics chip could not run the model; using the main processor", e)
                preferences.edit().putString(GPU, GPU_FAILS).apply()
            }
        } else if (gpu == GPU_TRYING) {
            preferences.edit().putString(GPU, GPU_FAILS).apply() // the app died while trying last time
        }
        chip = "CPU"
        return Engine(EngineConfig(modelPath = file.path, backend = Backend.CPU(), cacheDir = context.cacheDir.path))
            .also { it.initialize() }
    }

    /**
     * LiteRT-LM needs a real file, so the model is copied out of the APK once. This needs about
     * as much free space again as the model.
     */
    private fun copyOut(): File {
        val target = File(context.filesDir, "models/${BuildConfig.AI_MODEL}")
        if (target.length() == inApp) return target
        target.parentFile?.mkdirs()
        val partial = File(target.path + ".part")
        context.assets.open(BuildConfig.AI_MODEL).use { input -> partial.outputStream().use { input.copyTo(it, 1 shl 20) } }
        if (partial.length() != inApp || !partial.renameTo(target)) throw IOException("model copy incomplete")
        return target
    }

    /** Near-greedy, and short: the JSON needs about 60 tokens. */
    private fun config(maxTokens: Int = 120) = ConversationConfig(
        samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1, seed = 0),
        maxOutputToken = maxTokens,
    )

    private fun record(start: Long, valid: Boolean, answer: String?) {
        val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo).totalPss / 1024
        _lastRun.value = AiRun(SystemClock.elapsedRealtime() - start, memory, valid, chip, answer)
        Log.i("Sanket", "AI run: ${_lastRun.value}")
    }

    private fun initialState() = when {
        inApp == null -> AiState.NOT_IN_APP
        !isEnabled -> AiState.OFF
        engine != null -> AiState.READY
        else -> AiState.NOT_LOADED
    }

    private companion object {
        const val ENABLED = "aiEnabled"
        const val GPU = "aiGpu"
        const val GPU_TRYING = "trying"
        const val GPU_WORKS = "works"
        const val GPU_FAILS = "fails"
    }
}
