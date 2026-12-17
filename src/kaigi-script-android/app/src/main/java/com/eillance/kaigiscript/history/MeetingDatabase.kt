package com.eillance.kaigiscript.history

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "meeting_sessions")
data class MeetingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val startedAtEpochMs: Long,
    val durationSec: Float = 0f,
    val sourceLanguage: String,
    val targetLanguage: String,
    val speakerNamesJson: String = "{}",
)

@Entity(
    tableName = "meeting_utterances",
    foreignKeys = [
        ForeignKey(
            entity = MeetingSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId")],
)
data class UtteranceEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0L,
    val sessionId: Long,
    val utteranceId: Int,
    val startSec: Float,
    val endSec: Float,
    val speakerIndex: Int,
    val originalText: String,
    val translatedText: String?,
)

data class SessionSummaryRow(
    val id: Long,
    val title: String,
    val startedAtEpochMs: Long,
    val durationSec: Float,
    val sourceLanguage: String,
    val targetLanguage: String,
    val utteranceCount: Int,
    val translatedCount: Int,
)

@Dao
interface MeetingDao {
    @Insert
    suspend fun insertSession(session: MeetingSessionEntity): Long

    @Insert
    suspend fun insertUtterance(utterance: UtteranceEntity)

    @Query("SELECT * FROM meeting_sessions WHERE id = :sessionId")
    fun observeSession(sessionId: Long): Flow<MeetingSessionEntity?>

    @Query("SELECT * FROM meeting_sessions WHERE id = :sessionId")
    suspend fun getSession(sessionId: Long): MeetingSessionEntity?

    @Query("SELECT * FROM meeting_utterances WHERE sessionId = :sessionId ORDER BY startSec ASC, utteranceId ASC")
    fun observeUtterances(sessionId: Long): Flow<List<UtteranceEntity>>

    @Query(
        """
        SELECT s.id, s.title, s.startedAtEpochMs, s.durationSec, s.sourceLanguage, s.targetLanguage,
               COUNT(u.rowId) AS utteranceCount,
               SUM(CASE WHEN u.translatedText IS NOT NULL AND u.translatedText != '' THEN 1 ELSE 0 END) AS translatedCount
        FROM meeting_sessions s
        LEFT JOIN meeting_utterances u ON u.sessionId = s.id
        GROUP BY s.id
        ORDER BY s.startedAtEpochMs DESC
        """,
    )
    fun observeSummaries(): Flow<List<SessionSummaryRow>>

    @Query("UPDATE meeting_sessions SET durationSec = :durationSec WHERE id = :sessionId")
    suspend fun updateDuration(sessionId: Long, durationSec: Float)

    @Query("UPDATE meeting_sessions SET speakerNamesJson = :speakerNamesJson WHERE id = :sessionId")
    suspend fun updateSpeakerNames(sessionId: Long, speakerNamesJson: String)

    @Query("UPDATE meeting_utterances SET speakerIndex = :speakerIndex WHERE sessionId = :sessionId AND utteranceId = :utteranceId")
    suspend fun updateUtteranceSpeaker(sessionId: Long, utteranceId: Int, speakerIndex: Int)

    @Query("DELETE FROM meeting_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)
}

@Database(
    entities = [MeetingSessionEntity::class, UtteranceEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class MeetingDatabase : RoomDatabase() {
    abstract fun meetingDao(): MeetingDao
}
