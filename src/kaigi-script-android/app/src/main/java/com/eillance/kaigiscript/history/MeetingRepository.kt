package com.eillance.kaigiscript.history

import com.eillance.kaigiscript.core.pipeline.TranscriptUtterance
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.Json

data class MeetingSessionDetail(
    val session: MeetingSessionEntity,
    val utterances: List<TranscriptUtterance>,
    val speakerNames: Map<Int, String>,
) {
    val hasTranslations: Boolean
        get() = utterances.any { !it.translatedText.isNullOrBlank() }
}

class MeetingRepository(private val dao: MeetingDao) {

    private val json = Json { ignoreUnknownKeys = true }

    fun observeSummaries(): Flow<List<SessionSummaryRow>> = dao.observeSummaries()

    fun observeSession(sessionId: Long): Flow<MeetingSessionDetail?> =
        combine(dao.observeSession(sessionId), dao.observeUtterances(sessionId)) { session, rows ->
            if (session == null) {
                null
            } else {
                MeetingSessionDetail(
                    session = session,
                    utterances = rows.map { row ->
                        TranscriptUtterance(
                            id = row.utteranceId,
                            startSec = row.startSec,
                            endSec = row.endSec,
                            speakerIndex = row.speakerIndex,
                            originalText = row.originalText,
                            translatedText = row.translatedText,
                        )
                    },
                    speakerNames = decodeSpeakerNames(session.speakerNamesJson),
                )
            }
        }

    suspend fun createSession(
        title: String,
        startedAtEpochMs: Long,
        sourceLanguage: String,
        targetLanguage: String,
    ): Long = dao.insertSession(
        MeetingSessionEntity(
            title = title,
            startedAtEpochMs = startedAtEpochMs,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
        ),
    )

    suspend fun appendUtterance(sessionId: Long, utterance: TranscriptUtterance) {
        dao.insertUtterance(
            UtteranceEntity(
                sessionId = sessionId,
                utteranceId = utterance.id,
                startSec = utterance.startSec,
                endSec = utterance.endSec,
                speakerIndex = utterance.speakerIndex,
                originalText = utterance.originalText,
                translatedText = utterance.translatedText,
            ),
        )
    }

    suspend fun updateSpeakerIndices(sessionId: Long, mapping: Map<Int, Int>) {
        for ((utteranceId, speakerIndex) in mapping) {
            dao.updateUtteranceSpeaker(sessionId, utteranceId, speakerIndex)
        }
    }

    suspend fun renameSpeaker(sessionId: Long, speakerIndex: Int, name: String) {
        val session = dao.getSession(sessionId) ?: return
        val map = decodeSpeakerNames(session.speakerNamesJson).toMutableMap()
        val trimmed = name.trim()
        if (trimmed.isEmpty()) map.remove(speakerIndex) else map[speakerIndex] = trimmed
        dao.updateSpeakerNames(sessionId, encodeSpeakerNames(map))
    }

    suspend fun finishSession(sessionId: Long, durationSec: Float) {
        dao.updateDuration(sessionId, durationSec)
    }

    suspend fun deleteSession(sessionId: Long) {
        dao.deleteSession(sessionId)
    }

    private fun decodeSpeakerNames(raw: String): Map<Int, String> =
        runCatching {
            json.decodeFromString<Map<String, String>>(raw)
                .mapNotNull { (k, v) -> k.toIntOrNull()?.let { it to v } }
                .toMap()
        }.getOrDefault(emptyMap())

    private fun encodeSpeakerNames(map: Map<Int, String>): String =
        json.encodeToString(map.mapKeys { it.key.toString() })
}
