package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

enum class ReportType(val labelFa: String, val labelEn: String) {
    BUG("گزارش باگ", "Bug Report"),
    FEATURE("درخواست فیچر", "Feature Request");

    companion object {
        fun fromRaw(raw: String): ReportType =
            entries.firstOrNull { it.name == raw } ?: BUG
    }
}

enum class ReportPriority(val labelFa: String, val labelEn: String) {
    CRITICAL("بحرانی", "Critical"),
    HIGH("بالا", "High"),
    NORMAL("معمولی", "Normal"),
    LOW("کم", "Low");

    companion object {
        fun fromRaw(raw: String): ReportPriority =
            entries.firstOrNull { it.name == raw } ?: NORMAL
    }
}

enum class TargetAgent(val displayName: String, val badge: String, val tokenStyle: String) {
    CLAUDE_CODE("Claude Code", "Claude Code", "[Image #%d]"),
    ANTIGRAVITY_CLI("Antigravity CLI", "Antigravity", "@attachments/img_%02d.jpg"),
    MARKDOWN("Markdown", "Markdown", "![Image #%d](attachments/img_%02d.jpg)");

    companion object {
        fun fromRaw(raw: String): TargetAgent =
            entries.firstOrNull { it.name == raw } ?: CLAUDE_CODE
    }
}

enum class AsrLanguageMode(val localeTag: String, val labelFa: String, val shortCode: String) {
    PERSIAN("fa-IR", "فارسی (شنوا ریزه)", "FA"),
    ENGLISH("en-US", "English (TinyASR)", "EN"),
    BILINGUAL("fa-IR", "دوزبانه فارسی + EN", "FA+EN");

    companion object {
        fun fromRaw(raw: String): AsrLanguageMode =
            entries.firstOrNull { it.name == raw } ?: BILINGUAL
    }
}

@Entity(tableName = "reports")
data class ReportEntity(
    @PrimaryKey val id: String,
    val title: String,
    val type: String = ReportType.BUG.name,
    val priority: String = ReportPriority.NORMAL.name,
    val targetAgent: String = TargetAgent.CLAUDE_CODE.name,
    val languageMode: String = AsrLanguageMode.BILINGUAL.name,
    val asrModelUsed: String = "Shenava-Rizeh-v1.6 / Live ASR",
    val transcriptWithTokens: String = "",
    val moduleTag: String = "",
    val reporterName: String = "",
    val audioFilePath: String? = null,
    val durationMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "captured_photos",
    foreignKeys = [
        ForeignKey(
            entity = ReportEntity::class,
            parentColumns = ["id"],
            childColumns = ["reportId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("reportId")]
)
data class CapturedPhotoEntity(
    @PrimaryKey val id: String,
    val reportId: String,
    val tokenIndex: Int,
    val filePath: String,
    val caption: String = "",
    val spokenContext: String = "",
    val capturedAtMs: Long = 0L
)

data class ReportWithPhotos(
    @Embedded val report: ReportEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "reportId"
    )
    val photos: List<CapturedPhotoEntity>
) {
    val sortedPhotos: List<CapturedPhotoEntity>
        get() = photos.sortedBy { it.tokenIndex }
}
