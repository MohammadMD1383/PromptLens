package com.example.asr

object TranscriptNormalizer {

    private val photoTokenRegex = Regex("""\[Image #(\d+)]""")
    private val multiSpaceRegex = Regex("""[ \t]{2,}""")
    private val miPrefixRegex = Regex("""\b(ن?می)\s+([\u0600-\u06FF]+)""")
    private val haSuffixRegex = Regex("""([\u0600-\u06FF]+)\s+(ها|های|هایی|هام|هات|هاش)\b""")

    fun normalize(raw: String, enablePersianHalfSpace: Boolean = true): String {
        if (raw.isBlank()) return ""
        var text = raw
            .replace('ي', 'ی')
            .replace('ك', 'ک')
            .replace('ة', 'ه')
            .trim()

        if (enablePersianHalfSpace) {
            text = miPrefixRegex.replace(text) { m ->
                "${m.groupValues[1]}\u200C${m.groupValues[2]}"
            }
            text = haSuffixRegex.replace(text) { m ->
                "${m.groupValues[1]}\u200C${m.groupValues[2]}"
            }
        }

        // Ensure clean breathing space around [Image #N] tokens
        text = photoTokenRegex.replace(text) { m ->
            " [Image #${m.groupValues[1]}] "
        }

        return text
            .lines()
            .joinToString("\n") { line ->
                multiSpaceRegex.replace(line, " ").trim()
            }
            .trim()
    }

    fun buildSmartTitle(transcriptWithTokens: String, fallbackPrefix: String): String {
        val cleaned = photoTokenRegex.replace(transcriptWithTokens, " ")
            .replace(multiSpaceRegex, " ")
            .trim()
        if (cleaned.isEmpty()) return fallbackPrefix
        val firstSentence = cleaned
            .split('\n', '.', '؟', '!', '،')
            .firstOrNull { it.trim().length >= 6 }
            ?.trim()
            ?: cleaned
        return if (firstSentence.length <= 54) {
            firstSentence
        } else {
            firstSentence.take(51).trimEnd() + "…"
        }
    }

    fun extractLastContextSnippet(transcriptWithTokens: String, maxChars: Int = 72): String {
        val cleaned = photoTokenRegex.replace(transcriptWithTokens, "")
            .replace(multiSpaceRegex, " ")
            .trim()
        if (cleaned.length <= maxChars) return cleaned
        return "…" + cleaned.takeLast(maxChars).trimStart()
    }
}
