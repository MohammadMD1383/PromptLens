package com.example.export

import com.example.data.local.CapturedPhotoEntity
import com.example.data.local.ReportPriority
import com.example.data.local.ReportType
import com.example.data.local.ReportWithPhotos
import com.example.data.local.TargetAgent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface TranscriptSegment {
    data class PlainText(val text: String) : TranscriptSegment
    data class ImageToken(val tokenIndex: Int) : TranscriptSegment
}

object AgentPromptFormatter {

    private val tokenRegex = Regex("""\[Image #(\d+)]""")

    fun parseSegments(transcriptWithTokens: String): List<TranscriptSegment> {
        if (transcriptWithTokens.isEmpty()) return emptyList()
        val result = mutableListOf<TranscriptSegment>()
        var cursor = 0
        for (match in tokenRegex.findAll(transcriptWithTokens)) {
            if (match.range.first > cursor) {
                result.add(TranscriptSegment.PlainText(transcriptWithTokens.substring(cursor, match.range.first)))
            }
            val index = match.groupValues[1].toIntOrNull() ?: 1
            result.add(TranscriptSegment.ImageToken(index))
            cursor = match.range.last + 1
        }
        if (cursor < transcriptWithTokens.length) {
            result.add(TranscriptSegment.PlainText(transcriptWithTokens.substring(cursor)))
        }
        return result
    }

    fun formatDuration(durationMs: Long): String {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return "%02d:%02d".format(Locale.US, mins, secs)
    }

    fun attachmentRelativePath(photo: CapturedPhotoEntity): String =
        "attachments/img_%02d.jpg".format(Locale.US, photo.tokenIndex)

    fun formatPrompt(
        data: ReportWithPhotos,
        agentOverride: TargetAgent? = null
    ): String {
        val agent = agentOverride ?: TargetAgent.fromRaw(data.report.targetAgent)
        return when (agent) {
            TargetAgent.CLAUDE_CODE -> formatForClaudeCode(data)
            TargetAgent.ANTIGRAVITY_CLI -> formatForAntigravityCli(data)
            TargetAgent.MARKDOWN -> formatForMarkdown(data)
        }
    }

    private fun formatForClaudeCode(data: ReportWithPhotos): String {
        val report = data.report
        val photos = data.sortedPhotos
        val type = ReportType.fromRaw(report.type)
        val priority = ReportPriority.fromRaw(report.priority)
        val dateStr = formatIsoDate(report.createdAt)
        val rootTag = if (type == ReportType.BUG) "bug_report" else "feature_request"

        val body = report.transcriptWithTokens.ifBlank {
            "(No spoken transcript recorded — inspect attached images below.)"
        }

        return buildString {
            appendLine("<$rootTag>")
            appendLine("  <meta>")
            appendLine("    <title>${report.title}</title>")
            appendLine("    <type>${type.labelEn}</type>")
            appendLine("    <priority>${priority.labelEn}</priority>")
            if (report.moduleTag.isNotBlank()) {
                appendLine("    <module>${report.moduleTag}</module>")
            }
            if (report.reporterName.isNotBlank()) {
                appendLine("    <reported_by>${report.reporterName}</reported_by>")
            }
            appendLine("    <captured_at>$dateStr</captured_at>")
            appendLine("    <asr_engine>${report.asrModelUsed}</asr_engine>")
            appendLine("  </meta>")
            appendLine()
            appendLine("  <transcript_with_inline_refs>")
            appendLine(body.trim())
            appendLine("  </transcript_with_inline_refs>")
            if (photos.isNotEmpty()) {
                appendLine()
                appendLine("  <attachments>")
                photos.forEach { photo ->
                    val relPath = "./${attachmentRelativePath(photo)}"
                    val time = photo.recordingPositionMs?.let { " (at ${formatDuration(it)})" }.orEmpty()
                    val note = photo.caption.ifBlank { photo.spokenContext }.ifBlank { "Captured in context" }
                    appendLine("    - [Image #${photo.tokenIndex}] -> $relPath$time | $note")
                }
                appendLine("  </attachments>")
            }
            appendLine()
            appendLine("  <agent_instructions>")
            if (type == ReportType.BUG) {
                appendLine("    1. Inspect each referenced [Image #N] at the exact point it appears in the transcript.")
                appendLine("    2. Reproduce and locate the root cause in the codebase.")
                appendLine("    3. Propose a minimal, clean fix and verify edge cases.")
            } else {
                appendLine("    1. Review the feature request and every referenced [Image #N] inline.")
                appendLine("    2. Map out impacted screens/modules and confirm acceptance criteria.")
                appendLine("    3. Implement cleanly following existing architecture conventions.")
            }
            appendLine("  </agent_instructions>")
            append("</$rootTag>")
        }
    }

    private fun formatForAntigravityCli(data: ReportWithPhotos): String {
        val report = data.report
        val photos = data.sortedPhotos
        val type = ReportType.fromRaw(report.type)
        val priority = ReportPriority.fromRaw(report.priority)
        val dateStr = formatIsoDate(report.createdAt)

        // Replace [Image #N] with Antigravity CLI @attachments/img_0N.jpg inline reference
        val photoMap = photos.associateBy { it.tokenIndex }
        val inlineBody = tokenRegex.replace(report.transcriptWithTokens) { match ->
            val idx = match.groupValues[1].toIntOrNull() ?: 1
            val photo = photoMap[idx]
            if (photo != null) {
                "@${attachmentRelativePath(photo)}"
            } else {
                "@attachments/img_%02d.jpg".format(Locale.US, idx)
            }
        }.ifBlank { "(No spoken transcript — see attached screenshots.)" }

        return buildString {
            appendLine("---")
            appendLine("agent: antigravity-cli")
            appendLine("type: ${type.name.lowercase(Locale.US)}")
            appendLine("priority: ${priority.name.lowercase(Locale.US)}")
            appendLine("title: \"${report.title.replace("\"", "'")}\"")
            if (report.moduleTag.isNotBlank()) appendLine("module: \"${report.moduleTag}\"")
            if (report.reporterName.isNotBlank()) appendLine("reporter: \"${report.reporterName}\"")
            appendLine("captured_at: $dateStr")
            if (photos.isNotEmpty()) {
                appendLine("attachments:")
                photos.forEach { photo ->
                    appendLine("  - ${attachmentRelativePath(photo)}")
                }
            }
            appendLine("---")
            appendLine()
            appendLine("# ${type.labelEn}: ${report.title}")
            appendLine()
            appendLine("## Spoken Walkthrough (Inline Screenshot Refs)")
            appendLine()
            appendLine(inlineBody.trim())
            if (photos.isNotEmpty()) {
                appendLine()
                appendLine("## Visual Evidence Index")
                photos.forEach { photo ->
                    val rel = attachmentRelativePath(photo)
                    val time = photo.recordingPositionMs?.let { " · ${formatDuration(it)}" }.orEmpty()
                    val note = photo.caption.ifBlank { photo.spokenContext }.ifBlank { "Captured live" }
                    appendLine("- `@$rel` (Image #${photo.tokenIndex}$time): $note")
                }
            }
            appendLine()
            appendLine("## Next Action")
            if (type == ReportType.BUG) {
                append("Analyze the inline `@attachments/...` screenshots alongside the transcript, pinpoint the bug in this repository, and implement a verified fix.")
            } else {
                append("Design and implement this requested feature using the inline `@attachments/...` visual references.")
            }
        }
    }

    private fun formatForMarkdown(data: ReportWithPhotos): String {
        val report = data.report
        val photos = data.sortedPhotos
        val type = ReportType.fromRaw(report.type)
        val priority = ReportPriority.fromRaw(report.priority)
        val dateStr = formatIsoDate(report.createdAt)

        val inlineBody = tokenRegex.replace(report.transcriptWithTokens) { match ->
            val idx = match.groupValues[1].toIntOrNull() ?: 1
            "![Image #$idx](attachments/img_%02d.jpg)".format(Locale.US, idx)
        }.ifBlank { "_No transcript recorded._" }

        return buildString {
            appendLine("## [${type.labelEn}] ${report.title}")
            appendLine()
            appendLine("- **Priority:** ${priority.labelEn}")
            if (report.moduleTag.isNotBlank()) appendLine("- **Module:** `${report.moduleTag}`")
            if (report.reporterName.isNotBlank()) appendLine("- **Reporter:** ${report.reporterName}")
            appendLine("- **Captured:** $dateStr")
            appendLine()
            appendLine("### Description")
            appendLine()
            appendLine(inlineBody.trim())
            if (photos.isNotEmpty()) {
                appendLine()
                appendLine("### Attachments")
                photos.forEach { photo ->
                    val time = photo.recordingPositionMs?.let { " (${formatDuration(it)})" }.orEmpty()
                    val note = photo.caption.ifBlank { photo.spokenContext }.ifBlank { "Screenshot" }
                    appendLine("${photo.tokenIndex}. `${attachmentRelativePath(photo)}`$time — $note")
                }
            }
        }
    }

    private fun formatIsoDate(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return sdf.format(Date(epochMs))
    }
}
