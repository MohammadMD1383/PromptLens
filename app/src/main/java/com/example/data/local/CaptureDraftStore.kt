package com.example.data.local

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CaptureDraft(
    val reportId: String,
    val reportType: String,
    val priority: String,
    val languageMode: String,
    val transcript: String,
    val elapsedMs: Long,
    val audioFilePath: String?,
    val photos: List<Photo>
) {
    data class Photo(
        val id: String,
        val tokenIndex: Int,
        val filePath: String,
        val capturedAtMs: Long,
        val spokenContext: String,
        val caption: String
    )
}

/**
 * Keeps a copy of the recording in progress next to its media, so a crash or a killed process
 * doesn't lose it. The file is removed once the recording is saved or discarded.
 */
class CaptureDraftStore(private val reportsDir: File) {

    private fun draftFile(reportId: String) = File(File(reportsDir, reportId), FILE_NAME)

    fun write(draft: CaptureDraft) {
        val json = JSONObject().apply {
            put("reportId", draft.reportId)
            put("reportType", draft.reportType)
            put("priority", draft.priority)
            put("languageMode", draft.languageMode)
            put("transcript", draft.transcript)
            put("elapsedMs", draft.elapsedMs)
            put("audioFilePath", draft.audioFilePath ?: "")
            put("photos", JSONArray().apply {
                draft.photos.forEach { photo ->
                    put(JSONObject().apply {
                        put("id", photo.id)
                        put("tokenIndex", photo.tokenIndex)
                        put("filePath", photo.filePath)
                        put("capturedAtMs", photo.capturedAtMs)
                        put("spokenContext", photo.spokenContext)
                        put("caption", photo.caption)
                    })
                }
            })
        }
        val file = draftFile(draft.reportId)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "$FILE_NAME.tmp")
        temp.writeText(json.toString())
        temp.renameTo(file)
    }

    fun delete(reportId: String) {
        draftFile(reportId).delete()
    }

    fun deleteWithMedia(reportId: String) {
        File(reportsDir, reportId).deleteRecursively()
    }

    /** The most recent unsaved recording that still has something in it. */
    fun findLatest(): CaptureDraft? =
        reportsDir.listFiles().orEmpty()
            .map { File(it, FILE_NAME) }
            .filter { it.isFile }
            .sortedByDescending { it.lastModified() }
            .firstNotNullOfOrNull { file -> runCatching { read(file) }.getOrNull()?.takeIf { it.hasContent } }

    private val CaptureDraft.hasContent: Boolean
        get() = transcript.isNotBlank() || photos.isNotEmpty() || audioFilePath != null

    private fun read(file: File): CaptureDraft {
        val json = JSONObject(file.readText())
        val photosJson = json.getJSONArray("photos")
        val photos = (0 until photosJson.length()).map { photosJson.getJSONObject(it) }.map {
            CaptureDraft.Photo(
                id = it.getString("id"),
                tokenIndex = it.getInt("tokenIndex"),
                filePath = it.getString("filePath"),
                capturedAtMs = it.getLong("capturedAtMs"),
                spokenContext = it.getString("spokenContext"),
                caption = it.getString("caption")
            )
        }.filter { File(it.filePath).length() > 0L }
        // A photo that was still being saved when the app died leaves a reference to nothing.
        val savedIndexes = photos.map { it.tokenIndex }.toSet()
        val transcript = IMAGE_TOKEN.replace(json.getString("transcript")) { match ->
            if (match.groupValues[1].toIntOrNull() in savedIndexes) match.value else ""
        }.trim()
        return CaptureDraft(
            reportId = json.getString("reportId"),
            reportType = json.getString("reportType"),
            priority = json.getString("priority"),
            languageMode = json.getString("languageMode"),
            transcript = transcript,
            elapsedMs = json.getLong("elapsedMs"),
            audioFilePath = json.getString("audioFilePath").takeIf { it.isNotBlank() && File(it).length() > 44L },
            photos = photos
        )
    }

    private companion object {
        const val FILE_NAME = "draft.json"
        val IMAGE_TOKEN = Regex("""\[Image #(\d+)]""")
    }
}
