package com.example.asr

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AsrModelDescriptor(
    val id: String,
    val name: String,
    val subtitleFa: String,
    val architecture: String,
    val languages: String,
    val approxSizeLabel: String,
    val huggingFaceRepo: String,
    val sourceUrl: String,
    val isRecommended: Boolean = false
)

data class InstalledModelStatus(
    val descriptor: AsrModelDescriptor,
    val isInstalled: Boolean,
    val installedFilesCount: Int,
    val totalSizeBytes: Long,
    val vocabTokenCount: Int
)

sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState
    data class Downloading(
        val modelId: String,
        val currentFileName: String,
        val fileIndex: Int,
        val totalFiles: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : ModelDownloadState {
        val progressFraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }

    data class Completed(val modelId: String, val message: String) : ModelDownloadState
    data class Error(val modelId: String, val message: String) : ModelDownloadState
}

data class InstalledSherpaModelFiles(
    val modelId: String,
    val displayName: String,
    val encoderPath: String,
    val decoderPath: String,
    val joinerPath: String,
    val tokensPath: String,
    val isStreamingPreferred: Boolean
)

class ShenavaModelManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val catalog: List<AsrModelDescriptor> = listOf(
        AsrModelDescriptor(
            id = "Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx",
            name = "Shenava Rizeh v1.6 (Streaming)",
            subtitleFa = "مدل استریمینگ فارسی + انگلیسی بر پایه Zipformer2 برای ضبط مداوم بدون بوق و قطع‌وصل",
            architecture = "Zipformer2 RNN-T · Streaming · INT8",
            languages = "FA + EN",
            approxSizeLabel = "~70 MB",
            huggingFaceRepo = "Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx",
            sourceUrl = "https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx",
            isRecommended = true
        ),
        AsrModelDescriptor(
            id = "Reza2kn/Shenava-Rizeh-v1.5-sherpa-onnx",
            name = "Shenava Rizeh v1.5 (Sherpa-ONNX)",
            subtitleFa = "نسخه سبک برای تشخیص گفتار محاوره‌ای فارسی و اصطلاحات انگلیسی",
            architecture = "Zipformer2 Transducer · INT8",
            languages = "FA + EN",
            approxSizeLabel = "~70 MB",
            huggingFaceRepo = "Reza2kn/Shenava-Rizeh-v1.5-sherpa-onnx",
            sourceUrl = "https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.5-sherpa-onnx"
        ),
        AsrModelDescriptor(
            id = "Reza2kn/Shenava-Rizeh-v1.6-ONNX-fp16",
            name = "Shenava Rizeh v1.6 (ONNX FP16)",
            subtitleFa = "نسخه FP16 با دقت بالاتر برای کلمات فنی انگلیسی در میانه جملات فارسی",
            architecture = "Zipformer2 RNN-T · FP16",
            languages = "FA + EN",
            approxSizeLabel = "~120 MB",
            huggingFaceRepo = "Reza2kn/Shenava-Rizeh-v1.6-ONNX-fp16",
            sourceUrl = "https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.6-ONNX-fp16"
        )
    )

    private val _installedModels = MutableStateFlow<List<InstalledModelStatus>>(emptyList())
    val installedModels: StateFlow<List<InstalledModelStatus>> = _installedModels.asStateFlow()

    private val _downloadState = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    init {
        refreshInstalledStatus()
    }

    private fun modelDir(modelId: String): File {
        val safeName = modelId.replace("/", "_")
        return File(File(context.filesDir, "asr_models"), safeName)
    }

    private fun collectModelFiles(dir: File): List<File> {
        if (!dir.exists()) return emptyList()
        return dir.walkTopDown()
            .filter { it.isFile && it.length() > 0L && !it.name.endsWith(".part", ignoreCase = true) }
            .toList()
    }

    fun resolveModelFiles(modelId: String): InstalledSherpaModelFiles? {
        val descriptor = catalog.firstOrNull { it.id == modelId } ?: return null
        val dir = modelDir(modelId)
        val files = collectModelFiles(dir)
        if (files.isEmpty()) return null

        val tokensFile = files.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) } ?: return null

        val onnxFiles = files.filter { it.name.endsWith(".onnx", ignoreCase = true) }
        val streamingEncoder = onnxFiles.firstOrNull {
            it.relativeTo(dir).path.contains("streaming", ignoreCase = true) &&
                it.name.contains("encoder", ignoreCase = true) &&
                it.name.contains("int8", ignoreCase = true)
        } ?: onnxFiles.firstOrNull {
            it.relativeTo(dir).path.contains("streaming", ignoreCase = true) &&
                it.name.contains("encoder", ignoreCase = true)
        }

        val fallbackEncoder = onnxFiles.firstOrNull {
            it.name.contains("encoder", ignoreCase = true) && it.name.contains("int8", ignoreCase = true)
        } ?: onnxFiles.firstOrNull {
            it.name.contains("encoder", ignoreCase = true)
        }

        val encoderFile = streamingEncoder ?: fallbackEncoder ?: return null

        val decoderFile = onnxFiles.firstOrNull {
            it.name.contains("decoder", ignoreCase = true) && it.name.contains("int8", ignoreCase = true)
        } ?: onnxFiles.firstOrNull {
            it.name.contains("decoder", ignoreCase = true)
        } ?: return null

        val joinerFile = onnxFiles.firstOrNull {
            it.name.contains("joiner", ignoreCase = true) && it.name.contains("int8", ignoreCase = true)
        } ?: onnxFiles.firstOrNull {
            it.name.contains("joiner", ignoreCase = true)
        } ?: return null

        return InstalledSherpaModelFiles(
            modelId = modelId,
            displayName = descriptor.name,
            encoderPath = encoderFile.absolutePath,
            decoderPath = decoderFile.absolutePath,
            joinerPath = joinerFile.absolutePath,
            tokensPath = tokensFile.absolutePath,
            isStreamingPreferred = streamingEncoder != null
        )
    }

    fun resolveBestInstalledModel(preferredModelId: String): InstalledSherpaModelFiles? {
        resolveModelFiles(preferredModelId)?.let { return it }
        for (descriptor in catalog) {
            resolveModelFiles(descriptor.id)?.let { return it }
        }
        return null
    }

    fun refreshInstalledStatus() {
        val statuses = catalog.map { descriptor ->
            val dir = modelDir(descriptor.id)
            val files = collectModelFiles(dir)
            val resolved = resolveModelFiles(descriptor.id)
            val tokensFile = files.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) }
            val tokenCount = runCatching {
                tokensFile?.readLines()?.count { it.isNotBlank() } ?: 0
            }.getOrDefault(0)
            InstalledModelStatus(
                descriptor = descriptor,
                isInstalled = resolved != null,
                installedFilesCount = files.size,
                totalSizeBytes = files.sumOf { it.length() },
                vocabTokenCount = tokenCount
            )
        }
        _installedModels.value = statuses
    }

    fun isModelInstalled(modelId: String): Boolean =
        resolveModelFiles(modelId) != null

    suspend fun downloadModel(descriptor: AsrModelDescriptor) {
        withContext(Dispatchers.IO) {
            try {
                _downloadState.value = ModelDownloadState.Downloading(
                    modelId = descriptor.id,
                    currentFileName = "بررسی مخزن HuggingFace…",
                    fileIndex = 0,
                    totalFiles = 1,
                    downloadedBytes = 0L,
                    totalBytes = 0L
                )

                val fileList = fetchModelFileList(descriptor.huggingFaceRepo)
                if (fileList.isEmpty()) {
                    _downloadState.value = ModelDownloadState.Error(
                        modelId = descriptor.id,
                        message = "فایل‌های ONNX در مخزن ${descriptor.huggingFaceRepo} پیدا نشد."
                    )
                    return@withContext
                }

                val targetDir = modelDir(descriptor.id)
                if (!targetDir.exists()) targetDir.mkdirs()

                fileList.forEachIndexed { idx, fileName ->
                    if (!isActive) throw CancellationException("Download cancelled")
                    val url = "https://huggingface.co/${descriptor.huggingFaceRepo}/resolve/main/$fileName"
                    // Preserve subdirectories like streaming/encoder.int8.onnx to avoid overwrites.
                    val outFile = File(targetDir, fileName)
                    outFile.parentFile?.mkdirs()
                    val tempFile = File(outFile.parentFile, "${outFile.name}.part")

                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "PromptLens-Android/1.0")
                        .build()

                    client.newCall(req).execute().use { response ->
                        if (!response.isSuccessful) {
                            error("HTTP ${response.code} هنگام دریافت $fileName")
                        }
                        val body = response.body ?: error("پاسخ خالی برای $fileName")
                        val totalLen = body.contentLength()
                        var downloaded = 0L

                        body.byteStream().use { input ->
                            FileOutputStream(tempFile).use { output ->
                                val buffer = ByteArray(32 * 1024)
                                var read: Int
                                var lastEmit = 0L
                                while (input.read(buffer).also { read = it } != -1) {
                                    if (!isActive) {
                                        tempFile.delete()
                                        throw CancellationException("Download cancelled")
                                    }
                                    output.write(buffer, 0, read)
                                    downloaded += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit > 120L || downloaded == totalLen) {
                                        lastEmit = now
                                        _downloadState.value = ModelDownloadState.Downloading(
                                            modelId = descriptor.id,
                                            currentFileName = fileName,
                                            fileIndex = idx + 1,
                                            totalFiles = fileList.size,
                                            downloadedBytes = downloaded,
                                            totalBytes = totalLen
                                        )
                                    }
                                }
                            }
                        }

                        if (outFile.exists()) outFile.delete()
                        tempFile.renameTo(outFile)
                    }
                }

                refreshInstalledStatus()
                _downloadState.value = ModelDownloadState.Completed(
                    modelId = descriptor.id,
                    message = "مدل ${descriptor.name} با موفقیت آماده اجرا شد."
                )
            } catch (e: CancellationException) {
                _downloadState.value = ModelDownloadState.Idle
                throw e
            } catch (e: Exception) {
                _downloadState.value = ModelDownloadState.Error(
                    modelId = descriptor.id,
                    message = "خطا در دانلود مدل از HuggingFace: ${e.localizedMessage ?: "بررسی اتصال اینترنت"}"
                )
            }
        }
    }

    private fun fetchModelFileList(repoId: String): List<String> {
        val apiUrl = "https://huggingface.co/api/models/$repoId"
        val request = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", "PromptLens-Android/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("اتصال به HuggingFace ناموفق بود (HTTP ${response.code})")
            }
            val bodyStr = response.body?.string().orEmpty()
            val json = JSONObject(bodyStr)
            val siblings = json.optJSONArray("siblings") ?: return emptyList()
            val allNames = buildList {
                for (i in 0 until siblings.length()) {
                    val item = siblings.optJSONObject(i) ?: continue
                    val name = item.optString("rfilename", "")
                    if (name.isNotBlank()) add(name)
                }
            }

            val tokens = allNames.firstOrNull { it.equals("tokens.txt", ignoreCase = true) }
                ?: allNames.firstOrNull { it.endsWith("/tokens.txt", ignoreCase = true) }

            val onnxFiles = allNames.filter { it.endsWith(".onnx", ignoreCase = true) }

            // Prefer cache-aware streaming INT8 encoder when available (real-time low-latency ASR).
            val encoder = onnxFiles.firstOrNull {
                it.startsWith("streaming/", ignoreCase = true) &&
                    it.contains("encoder", ignoreCase = true) &&
                    it.contains("int8", ignoreCase = true)
            } ?: onnxFiles.firstOrNull {
                it.startsWith("streaming/", ignoreCase = true) &&
                    it.contains("encoder", ignoreCase = true) &&
                    !it.contains("int4", ignoreCase = true)
            } ?: onnxFiles.firstOrNull {
                it.contains("encoder", ignoreCase = true) && it.contains("int8", ignoreCase = true)
            } ?: onnxFiles.firstOrNull {
                it.contains("encoder", ignoreCase = true) && !it.contains("int4", ignoreCase = true)
            } ?: onnxFiles.firstOrNull {
                it.contains("encoder", ignoreCase = true)
            }

            val decoder = onnxFiles.firstOrNull {
                !it.contains("/") && it.contains("decoder", ignoreCase = true) && it.contains("int8", ignoreCase = true)
            } ?: onnxFiles.firstOrNull {
                it.contains("decoder", ignoreCase = true) && it.contains("int8", ignoreCase = true)
            } ?: onnxFiles.firstOrNull {
                it.contains("decoder", ignoreCase = true)
            }

            val joiner = onnxFiles.firstOrNull {
                !it.contains("/") && it.contains("joiner", ignoreCase = true) && it.contains("int8", ignoreCase = true)
            } ?: onnxFiles.firstOrNull {
                it.contains("joiner", ignoreCase = true) && it.contains("int8", ignoreCase = true)
            } ?: onnxFiles.firstOrNull {
                it.contains("joiner", ignoreCase = true)
            }

            return listOfNotNull(tokens, encoder, decoder, joiner).distinct()
        }
    }

    suspend fun deleteModel(modelId: String) {
        withContext(Dispatchers.IO) {
            runCatching { modelDir(modelId).deleteRecursively() }
            refreshInstalledStatus()
            if (_downloadState.value is ModelDownloadState.Completed ||
                _downloadState.value is ModelDownloadState.Error
            ) {
                _downloadState.value = ModelDownloadState.Idle
            }
        }
    }

    fun clearDownloadStatus() {
        _downloadState.value = ModelDownloadState.Idle
    }
}
