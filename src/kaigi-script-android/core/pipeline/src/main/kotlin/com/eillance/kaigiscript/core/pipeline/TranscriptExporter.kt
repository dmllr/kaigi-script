package com.eillance.kaigiscript.core.pipeline

enum class ExportScriptMode {
    ORIGINAL,
    TRANSLATED,
    BILINGUAL,
}

data class TranscriptUtterance(
    val id: Int,
    val startSec: Float,
    val endSec: Float,
    val speakerIndex: Int,
    val originalText: String,
    val translatedText: String? = null,
)

object TranscriptExporter {

    fun formatTimestamp(seconds: Float): String {
        val total = maxOf(0, seconds.toInt())
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return "%02d:%02d:%02d".format(h, m, s)
    }

    fun speakerName(
        speakerIndex: Int,
        speakerNames: Map<Int, String>,
        defaultSpeakerPrefix: String,
    ): String {
        if (speakerIndex < 0) return defaultSpeakerPrefix
        return speakerNames[speakerIndex]?.takeIf { it.isNotBlank() }
            ?: "$defaultSpeakerPrefix ${speakerIndex + 1}"
    }

    fun formatText(
        utterances: List<TranscriptUtterance>,
        speakerNames: Map<Int, String>,
        mode: ExportScriptMode,
        defaultSpeakerPrefix: String,
    ): String = buildString {
        for (u in utterances) {
            val stamp = formatTimestamp(u.startSec)
            val speaker = speakerName(u.speakerIndex, speakerNames, defaultSpeakerPrefix)
            when (mode) {
                ExportScriptMode.ORIGINAL -> {
                    append('[').append(stamp).append("] ").append(speaker).append(": ").append(u.originalText).append('\n')
                }
                ExportScriptMode.TRANSLATED -> {
                    val body = u.translatedText?.takeIf { it.isNotBlank() } ?: u.originalText
                    append('[').append(stamp).append("] ").append(speaker).append(": ").append(body).append('\n')
                }
                ExportScriptMode.BILINGUAL -> {
                    append('[').append(stamp).append("] ").append(speaker).append(": ").append(u.originalText).append('\n')
                    val tr = u.translatedText?.takeIf { it.isNotBlank() }
                    if (tr != null) {
                        append("  -> ").append(tr).append('\n')
                    }
                }
            }
        }
    }

    fun formatJsonl(
        utterances: List<TranscriptUtterance>,
        speakerNames: Map<Int, String>,
        defaultSpeakerPrefix: String,
    ): String = buildString {
        for (u in utterances) {
            val speaker = escapeJson(speakerName(u.speakerIndex, speakerNames, defaultSpeakerPrefix))
            val orig = escapeJson(u.originalText)
            val tr = u.translatedText?.let { "\"${escapeJson(it)}\"" } ?: "null"
            append("{\"id\":${u.id},\"startSec\":${u.startSec},\"endSec\":${u.endSec},")
            append("\"speaker\":\"$speaker\",\"original\":\"$orig\",\"translated\":$tr}\n")
        }
    }

    private fun escapeJson(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }
}
