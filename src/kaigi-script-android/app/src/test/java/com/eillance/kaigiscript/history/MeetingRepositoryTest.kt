package com.eillance.kaigiscript.history

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.eillance.kaigiscript.core.pipeline.TranscriptUtterance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class MeetingRepositoryTest {

    private lateinit var db: MeetingDatabase
    private lateinit var repo: MeetingRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            MeetingDatabase::class.java,
        ).allowMainThreadQueries().build()
        repo = MeetingRepository(db.meetingDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun storesDualScriptUtterancesRenamesSpeakersAndDeletesSession() = runTest {
        val sessionId = repo.createSession(
            title = "Weekly Sync",
            startedAtEpochMs = 1_700_000_000_000L,
            sourceLanguage = "ja",
            targetLanguage = "en",
        )
        repo.appendUtterance(
            sessionId,
            TranscriptUtterance(1, 1.0f, 3.5f, 0, "こんにちは。", "Hello."),
        )
        repo.appendUtterance(
            sessionId,
            TranscriptUtterance(2, 4.0f, 7.0f, 1, "始めましょう。", "Let's begin."),
        )
        repo.renameSpeaker(sessionId, speakerIndex = 0, name = "Kenji")
        repo.updateSpeakerIndices(sessionId, mapOf(1 to 0, 2 to 1))
        repo.finishSession(sessionId, durationSec = 7.0f)

        val detail = repo.observeSession(sessionId).first()
        assertNotNull(detail)
        assertEquals("Weekly Sync", detail.session.title)
        assertEquals(2, detail.utterances.size)
        assertEquals("こんにちは。", detail.utterances[0].originalText)
        assertEquals("Hello.", detail.utterances[0].translatedText)
        assertEquals("Kenji", detail.speakerNames[0])
        assertTrue(detail.hasTranslations)

        val summaries = repo.observeSummaries().first()
        assertEquals(1, summaries.size)
        assertEquals(2, summaries.single().utteranceCount)

        repo.deleteSession(sessionId)
        assertNull(repo.observeSession(sessionId).first())
    }
}
