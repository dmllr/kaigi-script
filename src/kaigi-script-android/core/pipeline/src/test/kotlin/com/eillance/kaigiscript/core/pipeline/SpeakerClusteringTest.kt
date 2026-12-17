package com.eillance.kaigiscript.core.pipeline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeakerClusteringTest {

    @Test
    fun onlineClustererSeparatesDistinctVoicesAndHandlesShortSegments() {
        val clusterer = SpeakerClusterer(threshold = 0.40f, maxSpeakers = 2, minReliableSeconds = 1.0f)
        // Before any speaker exists, a short segment returns -1
        assertEquals(-1, clusterer.assign(floatArrayOf(1f, 0f, 0f), seconds = 0.5f))
        assertEquals(0, clusterer.speakerCount)

        // Two orthogonal speakers
        assertEquals(0, clusterer.assign(floatArrayOf(1f, 0f, 0f), seconds = 3.0f))
        assertEquals(1, clusterer.assign(floatArrayOf(0f, 1f, 0f), seconds = 3.0f))
        assertEquals(2, clusterer.speakerCount)

        // Similar to speaker 0 -> joins 0
        assertEquals(0, clusterer.assign(floatArrayOf(0.95f, 0.1f, 0f), seconds = 2.0f))
        // Short segment assigned to nearest without creating speaker
        assertEquals(1, clusterer.assign(floatArrayOf(0.1f, 0.99f, 0f), seconds = 0.4f))
        // Third orthogonal voice hits maxSpeakers=2 -> assigned to nearest
        val forced = clusterer.assign(floatArrayOf(0f, 0f, 1f), seconds = 2.0f)
        assertTrue(forced in 0..1)
        assertEquals(2, clusterer.speakerCount)

        clusterer.reset()
        assertEquals(0, clusterer.speakerCount)
    }

    @Test
    fun refinerMergesClustersAbsorbsMinorShareAndNumbersByFirstAppearance() {
        val refiner = SpeakerRefiner(threshold = 0.40f, minReliableSec = 2.0f, minShare = 0.05)
        assertEquals(emptyMap(), refiner.refine(emptyList()))

        // Single reliable item maps all to 0
        val single = listOf(SpeakerRefiner.Item(1, floatArrayOf(1f, 0f), 3f, 0f))
        assertEquals(mapOf(1 to 0), refiner.refine(single))

        val items = listOf(
            // Speaker B appears first (t=0s)
            SpeakerRefiner.Item(10, floatArrayOf(0f, 1f, 0f), 20f, 0f),
            // Speaker A appears second (t=5s)
            SpeakerRefiner.Item(11, floatArrayOf(1f, 0f, 0f), 20f, 5f),
            // Another turn from Speaker B (t=10s)
            SpeakerRefiner.Item(12, floatArrayOf(0.05f, 0.98f, 0f), 20f, 10f),
            // Tiny noise cluster (< 5% of total 62s) closest to Speaker A -> absorbed into A
            SpeakerRefiner.Item(13, floatArrayOf(0.35f, 0f, 0.93f), 2.1f, 15f),
            // Short unreliable segment closest to Speaker B -> assigned to B
            SpeakerRefiner.Item(14, floatArrayOf(0f, 0.9f, 0.1f), 0.5f, 20f),
        )
        val labels = refiner.refine(items)
        // First appearance: item 10 (t=0s) must be speaker 0, item 11 (t=5s) must be speaker 1
        assertEquals(0, labels[10])
        assertEquals(1, labels[11])
        assertEquals(0, labels[12])
        assertEquals(1, labels[13])
        assertEquals(0, labels[14])
    }
}
