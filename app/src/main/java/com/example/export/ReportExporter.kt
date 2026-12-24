package com.example.export

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.ReportWithPhotos
import com.example.data.local.TargetAgent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ReportExporter {

    private fun authority(context: Context): String = "${context.packageName}.fileprovider"

    fun copyPromptToClipboard(context: Context, label: String, promptText: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, promptText))
    }

    fun sharePromptAndPhotos(
        context: Context,
        data: ReportWithPhotos,
        agent: TargetAgent
    ): Result<Unit> = runCatching {
        val formattedPrompt = AgentPromptFormatter.formatPrompt(data, agent)
        val photoUris = ArrayList<Uri>()
        data.sortedPhotos.forEach { photo ->
            val file = File(photo.filePath)
            if (file.exists()) {
                val uri = FileProvider.getUriForFile(context, authority(context), file)
                photoUris.add(uri)
            }
        }

        val shareIntent = if (photoUris.isEmpty()) {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, data.report.title)
                putExtra(Intent.EXTRA_TEXT, formattedPrompt)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_SUBJECT, data.report.title)
                putExtra(Intent.EXTRA_TEXT, formattedPrompt)
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, photoUris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val chooser = Intent.createChooser(shareIntent, "اشتراک‌گذاری گزارش برای ${agent.displayName}")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    suspend fun exportAndShareZipBundle(
        context: Context,
        data: ReportWithPhotos,
        agent: TargetAgent,
        includeAudio: Boolean
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val formattedPrompt = AgentPromptFormatter.formatPrompt(data, agent)
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeSlug = data.report.id.take(8).lowercase(Locale.US)
            val zipFile = File(exportDir, "promptlens_${agent.name.lowercase(Locale.US)}_$safeSlug.zip")

            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                // 1. PROMPT.md
                zos.putNextEntry(ZipEntry("PROMPT.md"))
                zos.write(formattedPrompt.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // 2. report.json (structured metadata for CLI scripts)
                val metaJson = JSONObject().apply {
                    put("id", data.report.id)
                    put("title", data.report.title)
                    put("type", data.report.type)
                    put("priority", data.report.priority)
                    put("targetAgent", agent.name)
                    put("moduleTag", data.report.moduleTag)
                    put("reporterName", data.report.reporterName)
                    put("asrModelUsed", data.report.asrModelUsed)
                    put("durationMs", data.report.durationMs)
                    put("createdAt", data.report.createdAt)
                    put("transcript", data.report.transcriptWithTokens)
                    val arr = JSONArray()
                    data.sortedPhotos.forEach { photo ->
                        arr.put(JSONObject().apply {
                            put("index", photo.tokenIndex)
                            put("token", "[Image #${photo.tokenIndex}]")
                            put("path", AgentPromptFormatter.attachmentRelativePath(photo))
                            put("caption", photo.caption)
                            put("spokenContext", photo.spokenContext)
                            put("capturedAtMs", photo.recordingPositionMs ?: JSONObject.NULL)
                        })
                    }
                    put("attachments", arr)
                }
                zos.putNextEntry(ZipEntry("report.json"))
                zos.write(metaJson.toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // 3. attachments/img_01.jpg ...
                data.sortedPhotos.forEach { photo ->
                    val imgFile = File(photo.filePath)
                    if (imgFile.exists()) {
                        zos.putNextEntry(ZipEntry(AgentPromptFormatter.attachmentRelativePath(photo)))
                        FileInputStream(imgFile).use { fis -> fis.copyTo(zos) }
                        zos.closeEntry()
                    }
                }

                // 4. Optional audio/recording.wav
                if (includeAudio && !data.report.audioFilePath.isNullOrBlank()) {
                    val wavFile = File(data.report.audioFilePath)
                    if (wavFile.exists() && wavFile.length() > 44L) {
                        zos.putNextEntry(ZipEntry("audio/recording.wav"))
                        FileInputStream(wavFile).use { fis -> fis.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }

            withContext(Dispatchers.Main) {
                val zipUri = FileProvider.getUriForFile(context, authority(context), zipFile)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_SUBJECT, "PromptLens Bundle: ${data.report.title}")
                    putExtra(Intent.EXTRA_TEXT, "Unzip inside your repo and open PROMPT.md with ${agent.displayName}.")
                    putExtra(Intent.EXTRA_STREAM, zipUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, "ارسال بسته ZIP برای ${agent.displayName}")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(chooser)
            }
            zipFile
        }
    }
}
