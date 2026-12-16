package com.heyiq.ai

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed class ModelState {
    data object NotDownloaded : ModelState()
    data class Downloading(
        val progress: Float,
        val mbDownloaded: Int,
        val totalMb: Int
    ) : ModelState()
    data object Loading : ModelState()
    data class Ready(val modelName: String) : ModelState()
    data class Error(val msg: String) : ModelState()
}

/**
 * Manages the on-device quantized Qwen 2.5 0.5B Instruct (.task) model lifecycle:
 * - Streaming resumable download with .part temp file & atomic rename
 * - ADB dev fallback path (/data/local/tmp/heyiq-local-llm.task)
 * - Safe CPU-backed MediaPipe LlmInference initialization + per-request session cleanup
 */
class OnDeviceLlmEngine(context: Context) {

    private val appContext = context.applicationContext
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inferenceMutex = Mutex()
    private val downloadMutex = Mutex()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    private var llmInference: LlmInference? = null

    @Volatile
    private var loadedModelPath: String? = null

    private var downloadJob: Job? = null

    private val _modelState = MutableStateFlow<ModelState>(ModelState.NotDownloaded)
    val modelState: StateFlow<ModelState> = _modelState.asStateFlow()

    init {
        refreshStatusAndWarmUpIfPresent()
    }

    fun isModelFileAvailable(): Boolean = resolveAvailableModelFile() != null

    fun refreshStatusAndWarmUpIfPresent() {
        val current = _modelState.value
        if (current is ModelState.Downloading) return

        val existingFile = resolveAvailableModelFile()
        if (existingFile == null) {
            if (llmInference == null) {
                _modelState.value = ModelState.NotDownloaded
            }
            return
        }

        if (llmInference != null && loadedModelPath == existingFile.absolutePath) {
            _modelState.value = ModelState.Ready(MODEL_DISPLAY_NAME)
            return
        }

        engineScope.launch {
            reloadEngineFromDisk()
        }
    }

    fun reloadFromDiskAsync() {
        val current = _modelState.value
        if (current is ModelState.Downloading) return

        engineScope.launch {
            reloadEngineFromDisk()
        }
    }

    fun startDownload() {
        if (downloadJob?.isActive == true) return
        downloadJob = engineScope.launch {
            downloadModelSuspend()
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        refreshStatusAndWarmUpIfPresent()
    }

    suspend fun generate(prompt: String): Result<String> = withContext(Dispatchers.IO) {
        inferenceMutex.withLock {
            val engine = ensureEngineLoadedLocked()
                ?: return@withContext Result.failure(
                    IllegalStateException("Local AI model not downloaded yet.")
                )

            val startedAt = System.currentTimeMillis()
            val sessionOptions = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(0.1f)
                .setTopK(10)
                .setRandomSeed(42)
                .build()

            var session: LlmInferenceSession? = null
            try {
                session = LlmInferenceSession.createFromOptions(engine, sessionOptions)
                session.addQueryChunk(prompt)
                val response = session.generateResponse().orEmpty().trim()
                val elapsed = System.currentTimeMillis() - startedAt
                Log.d(LOG_TAG, "LLM inference completed in ${elapsed}ms: $response")
                Result.success(response)
            } catch (err: Throwable) {
                Log.e(LOG_TAG, "LLM session inference failed", err)
                Result.failure(err)
            } finally {
                runCatching { session?.close() }
            }
        }
    }

    fun close() {
        downloadJob?.cancel()
        downloadJob = null
        runCatching { llmInference?.close() }
        llmInference = null
        loadedModelPath = null
    }

    private suspend fun reloadEngineFromDisk() {
        inferenceMutex.withLock {
            val file = resolveAvailableModelFile()
            if (file == null) {
                runCatching { llmInference?.close() }
                llmInference = null
                loadedModelPath = null
                _modelState.value = ModelState.NotDownloaded
                return
            }

            if (llmInference != null && loadedModelPath != file.absolutePath) {
                runCatching { llmInference?.close() }
                llmInference = null
                loadedModelPath = null
            }

            ensureEngineLoadedLocked()
        }
    }

    private fun ensureEngineLoadedLocked(): LlmInference? {
        val file = resolveAvailableModelFile()
        if (file == null) {
            if (_modelState.value !is ModelState.Downloading) {
                _modelState.value = ModelState.NotDownloaded
            }
            return null
        }

        llmInference?.let { existing ->
            if (loadedModelPath == file.absolutePath) {
                _modelState.value = ModelState.Ready(MODEL_DISPLAY_NAME)
                return existing
            }
            runCatching { existing.close() }
            llmInference = null
            loadedModelPath = null
        }

        _modelState.value = ModelState.Loading
        Log.d(LOG_TAG, "Initializing MediaPipe LlmInference (CPU) from ${file.absolutePath}")

        return runCatching {
            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(file.absolutePath)
                .setMaxTokens(512)
                .setPreferredBackend(LlmInference.Backend.CPU)
                .build()

            LlmInference.createFromOptions(appContext, options).also { engine ->
                llmInference = engine
                loadedModelPath = file.absolutePath
                _modelState.value = ModelState.Ready(MODEL_DISPLAY_NAME)
                Log.d(LOG_TAG, "MediaPipe LlmInference ready: $MODEL_DISPLAY_NAME")
            }
        }.getOrElse { err ->
            Log.e(LOG_TAG, "Failed to load MediaPipe LlmInference", err)
            _modelState.value = ModelState.Error(
                err.localizedMessage ?: "Failed to load local AI model"
            )
            null
        }
    }

    private suspend fun downloadModelSuspend() = downloadMutex.withLock {
        val existing = resolveAvailableModelFile()
        if (existing != null) {
            reloadEngineFromDisk()
            return@withLock
        }

        val modelsDir = File(appContext.filesDir, MODELS_DIR_NAME).apply { mkdirs() }
        val targetFile = File(modelsDir, MODEL_FILE_NAME)
        val partFile = File(modelsDir, "$MODEL_FILE_NAME.part")

        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (existingBytes < 0L) existingBytes = 0L

        _modelState.value = ModelState.Downloading(
            progress = 0f,
            mbDownloaded = (existingBytes / BYTES_PER_MB).toInt(),
            totalMb = DEFAULT_EXPECTED_MB
        )

        try {
            val requestBuilder = Request.Builder().url(DEFAULT_MODEL_URL)
            if (existingBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingBytes-")
                Log.d(LOG_TAG, "Resuming model download from byte $existingBytes")
            } else {
                Log.d(LOG_TAG, "Starting model download: $DEFAULT_MODEL_URL")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                // If server rejected the Range header (416), restart cleanly from byte 0
                if (response.code == 416) {
                    runCatching { partFile.delete() }
                    throw IllegalStateException("Download range expired — tap Download to retry")
                }

                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed (HTTP ${response.code})")
                }

                val body = response.body
                    ?: throw IllegalStateException("Empty download response")

                val isPartialResume = response.code == 206 && existingBytes > 0L
                val appendMode = isPartialResume
                val resumeOffset = if (isPartialResume) existingBytes else 0L
                val contentLength = body.contentLength()
                val totalBytes = when {
                    contentLength > 0L -> resumeOffset + contentLength
                    else -> DEFAULT_EXPECTED_MB.toLong() * BYTES_PER_MB
                }

                var downloadedBytes = resumeOffset
                var lastEmitTimeMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile, appendMode).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (currentCoroutineContext().isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitTimeMs >= 250L || downloadedBytes >= totalBytes) {
                                lastEmitTimeMs = now
                                val progress = (downloadedBytes.toFloat() / totalBytes.toFloat())
                                    .coerceIn(0f, 1f)
                                val mbDone = (downloadedBytes / BYTES_PER_MB).toInt()
                                val mbTotal = (totalBytes / BYTES_PER_MB).toInt()
                                    .coerceAtLeast(mbDone)
                                _modelState.value = ModelState.Downloading(
                                    progress = progress,
                                    mbDownloaded = mbDone,
                                    totalMb = mbTotal
                                )
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (partFile.length() < MIN_VALID_MODEL_BYTES) {
                runCatching { partFile.delete() }
                throw IllegalStateException("Downloaded file was incomplete or invalid")
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            val renamed = partFile.renameTo(targetFile)
            if (!renamed) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            Log.d(LOG_TAG, "Model download complete (${targetFile.length() / BYTES_PER_MB} MB)")
            reloadEngineFromDisk()
        } catch (err: Throwable) {
            if (err is kotlinx.coroutines.CancellationException) {
                throw err
            }
            Log.e(LOG_TAG, "Model download error", err)
            _modelState.value = ModelState.Error(
                err.localizedMessage ?: "Model download failed"
            )
        }
    }

    private fun resolveAvailableModelFile(): File? {
        val primary = File(File(appContext.filesDir, MODELS_DIR_NAME), MODEL_FILE_NAME)
        if (primary.exists() && primary.isFile && primary.length() >= MIN_VALID_MODEL_BYTES) {
            return primary
        }
        val devFallback = File(DEV_FALLBACK_PATH)
        if (devFallback.exists() && devFallback.isFile && devFallback.canRead() &&
            devFallback.length() >= MIN_VALID_MODEL_BYTES
        ) {
            return devFallback
        }
        return null
    }

    companion object {
        private const val LOG_TAG = "HeyIQ_LLM"
        private const val MODELS_DIR_NAME = "models"
        private const val MODEL_FILE_NAME = "heyiq-local-llm.task"
        private const val DEV_FALLBACK_PATH = "/data/local/tmp/heyiq-local-llm.task"
        private const val MODEL_DISPLAY_NAME = "Qwen 2.5 0.5B"
        private const val BYTES_PER_MB = 1024L * 1024L
        private const val DEFAULT_EXPECTED_MB = 547
        private const val MIN_VALID_MODEL_BYTES = 20L * 1024L * 1024L

        const val DEFAULT_MODEL_URL =
            "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task?download=true"
    }
}
