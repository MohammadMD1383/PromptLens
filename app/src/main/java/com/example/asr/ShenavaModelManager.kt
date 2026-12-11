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

class ShenavaModelManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val catalog: List<AsrModelDescriptor> = listOf(
        AsrModelDescriptor(
            id = "Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx",
            name = "Shenava Rizeh v1.6 (Sherpa-ONNX)",
            subtitleFa = "مدل فاین‌تیون‌شده فارسی + انگلیسی بر پایه Zipformer2 با دقت بالا و حجم کم",
            architecture = "Zipformer2 RNN-T · 60M · INT8",
            languages = "FA + EN",
            approxSizeLabel = "~34 MB",
            huggingFaceRepo = "Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx",
            sourceUrl = "https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx",
            isRecommended = true
        ),
        AsrModelDescriptor(
            id = "Reza2kn/Shenava-Rizeh-v1.5-sherpa-onnx",
            name = "Shenava Rizeh v1.5 (TinyASR / ONNX)",
            subtitleFa = "نسخه استریمینگ سبک برای تشخیص گفتار محاوره‌ای فارسی و اصطلاحات انگلیسی",
            architecture = "Zipformer2 Transducer · 4-bit / INT8",
            languages = "FA + EN",
            approxSizeLabel = "~34 MB",
            huggingFaceRepo = "Reza2kn/Shenava-Rizeh-v1.5-sherpa-onnx",
            sourceUrl = "https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.5-sherpa-onnx"
        ),
        AsrModelDescriptor(
            id = "Reza2kn/Shenava-Rizeh-v1.6-ONNX-fp16",
            name = "Shenava Rizeh v1.6 (ONNX FP16)",
            subtitleFa = "نسخه FP16 با دقت بالاتر برای کلمات فنی انگلیسی در میانه جملات فارسی",
            architecture = "Zipformer2 RNN-T · FP16",
            languages = "FA + EN",
            approxSizeLabel = "~65 MB",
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

    fun refreshInstalledStatus() {
        val statuses = catalog.map { descriptor ->
            val dir = modelDir(descriptor.id)
            val files = dir.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()
            val hasTokens = files.any { it.name.equals("tokens.txt", ignoreCase = true) }
            val hasWeights = files.any { it.name.endsWith(".onnx", ignoreCase = true) }
            val tokensFile = files.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) }
            val tokenCount = runCatching {
                tokensFile?.readLines()?.count { it.isNotBlank() } ?: 0
            }.getOrDefault(0)
            InstalledModelStatus(
                descriptor = descriptor,
                isInstalled = hasTokens && hasWeights,
                installedFilesCount = files.size,
                totalSizeBytes = files.sumOf { it.length() },
                vocabTokenCount = tokenCount
            )
        }
        _installedModels.value = statuses
    }

    fun isModelInstalled(modelId: String): Boolean =
        _installedModels.value.firstOrNull { it.descriptor.id == modelId }?.isInstalled == true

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
                    val outFile = File(targetDir, fileName.substringAfterLast("/"))
                    val tempFile = File(targetDir, "${outFile.name}.part")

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
                                val buffer = ByteArray(16 * 1024)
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
                                            currentFileName = outFile.name,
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
                    message = "مدل ${descriptor.name} با موفقیت روی دستگاه ذخیره شد."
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

            val tokens = allNames.filter { it.endsWith("tokens.txt", ignoreCase = true) }
            val int8Onnx = allNames.filter {
                it.endsWith(".onnx", ignoreCase = true) && it.contains("int8", ignoreCase = true)
            }
            val anyOnnx = allNames.filter { it.endsWith(".onnx", ignoreCase = true) }
            val selectedWeights = if (int8Onnx.isNotEmpty()) int8Onnx else anyOnnx

            return (tokens + selectedWeights).distinct()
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
