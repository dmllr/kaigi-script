package com.eillance.kaigiscript.core.pipeline

import kotlin.math.sqrt

fun interface SpeakerExtractor {
    fun extract(samples: FloatArray): FloatArray
}

/**
 * Online duration-weighted cosine speaker clustering during live meetings (ADR-0003).
 */
class SpeakerClusterer(
    private val threshold: Float = 0.40f,
    private val maxSpeakers: Int = 20,
    private val minReliableSeconds: Float = 1.0f,
) {
    private val sums = mutableListOf<FloatArray>()
    private val weights = mutableListOf<Float>()

    val speakerCount: Int get() = sums.size

    fun assign(embedding: FloatArray, seconds: Float): Int {
        val unit = normalize(embedding)
        var best = -1
        var bestSim = -1f
        for (i in sums.indices) {
            val sim = cosine(unit, sums[i])
            if (sim > bestSim) {
                bestSim = sim
                best = i
            }
        }
        if (seconds < minReliableSeconds) return best
        if (best >= 0 && (bestSim >= threshold || sums.size >= maxSpeakers)) {
            val sum = sums[best]
            for (k in sum.indices) sum[k] += unit[k] * seconds
            weights[best] += seconds
            return best
        }
        sums.add(FloatArray(unit.size) { unit[it] * seconds })
        weights.add(seconds)
        return sums.size - 1
    }

    fun reset() {
        sums.clear()
        weights.clear()
    }
}

/**
 * End-of-meeting average-linkage (UPGMA) agglomerative speaker refinement with minor-cluster
 * absorption and first-appearance renumbering (ADR-0003).
 */
class SpeakerRefiner(
    private val threshold: Float = 0.40f,
    private val minReliableSec: Float = 2.0f,
    private val minShare: Double = 0.02,
) {
    data class Item(
        val id: Int,
        val embedding: FloatArray,
        val seconds: Float,
        val startSec: Float,
    )

    fun refine(items: List<Item>): Map<Int, Int> {
        if (items.isEmpty()) return emptyMap()
        val unit = items.map { normalize(it.embedding) }
        val reliable = items.indices.filter { items[it].seconds >= minReliableSec }
        if (reliable.size < 2) return items.associate { it.id to 0 }

        val n = reliable.size
        val members = MutableList(n) { mutableListOf(it) }
        val cs = Array(n) { i -> FloatArray(n) { j -> dot(unit[reliable[i]], unit[reliable[j]]) } }
        val alive = BooleanArray(n) { true }

        while (true) {
            var best = -2f
            var bi = -1
            var bj = -1
            for (i in 0 until n) {
                if (!alive[i]) continue
                for (j in i + 1 until n) {
                    if (alive[j] && cs[i][j] > best) {
                        best = cs[i][j]
                        bi = i
                        bj = j
                    }
                }
            }
            if (bi < 0 || best < threshold) break
            val ni = members[bi].size.toFloat()
            val nj = members[bj].size.toFloat()
            for (k in 0 until n) {
                if (alive[k] && k != bi && k != bj) {
                    val merged = (cs[bi][k] * ni + cs[bj][k] * nj) / (ni + nj)
                    cs[bi][k] = merged
                    cs[k][bi] = merged
                }
            }
            members[bi].addAll(members[bj])
            members[bj].clear()
            alive[bj] = false
        }

        val clusters = (0 until n).filter { alive[it] }.map { c -> members[c].map { reliable[it] } }
        val centroids = clusters.map { cluster ->
            val v = FloatArray(unit[0].size)
            for (i in cluster) {
                val w = items[i].seconds
                for (k in v.indices) v[k] += unit[i][k] * w
            }
            normalize(v)
        }

        val totalSec = reliable.sumOf { items[it].seconds.toDouble() }
        val major = clusters.indices.filter { k ->
            clusters[k].sumOf { items[it].seconds.toDouble() } >= minShare * totalSec
        }.ifEmpty {
            listOf(clusters.indices.maxBy { k -> clusters[k].sumOf { items[it].seconds.toDouble() } })
        }

        val raw = IntArray(items.size)
        clusters.forEachIndexed { k, c -> c.forEach { raw[it] = k } }
        for (i in items.indices) {
            if (items[i].seconds < minReliableSec || raw[i] !in major) {
                raw[i] = major.maxBy { dot(unit[i], centroids[it]) }
            }
        }

        val order = items.indices.sortedBy { items[it].startSec }
        val rename = HashMap<Int, Int>()
        for (i in order) {
            rename.getOrPut(raw[i]) { rename.size }
        }
        return items.indices.associate { items[it].id to rename.getValue(raw[it]) }
    }
}

private fun normalize(v: FloatArray): FloatArray {
    var normSq = 0f
    for (x in v) normSq += x * x
    val denom = sqrt(normSq) + 1e-9f
    return FloatArray(v.size) { v[it] / denom }
}

private fun dot(a: FloatArray, b: FloatArray): Float {
    var s = 0f
    for (k in a.indices) s += a[k] * b[k]
    return s
}

private fun cosine(unit: FloatArray, sum: FloatArray): Float {
    var d = 0f
    var n = 0f
    for (k in unit.indices) {
        d += unit[k] * sum[k]
        n += sum[k] * sum[k]
    }
    return d / (sqrt(n) + 1e-9f)
}
