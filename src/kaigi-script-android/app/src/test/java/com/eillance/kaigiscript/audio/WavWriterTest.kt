package com.eillance.kaigiscript.audio

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals

class WavWriterTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun writesValid16BitMonoRiffHeaderAndSamples() {
        val file = temp.newFile("out.wav")
        WavWriter(file, sampleRate = 16000).use { writer ->
            writer.write(floatArrayOf(0f, 0.5f, -0.5f, 1.0f))
        }
        val bytes = file.readBytes()
        assertEquals(44 + 8, bytes.size)
        assertEquals("RIFF", bytes.copyOfRange(0, 4).decodeToString())
        assertEquals("WAVE", bytes.copyOfRange(8, 12).decodeToString())
        assertEquals("data", bytes.copyOfRange(36, 40).decodeToString())
    }
}
