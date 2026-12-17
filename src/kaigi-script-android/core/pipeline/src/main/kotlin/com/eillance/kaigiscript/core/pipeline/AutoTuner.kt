package com.eillance.kaigiscript.core.pipeline

enum class DenoiserMode {
    OFF,
    GTCRN_VAD,
    GTCRN_FULL,
    DPDFNET,
}

data class TuningDecision(
    val mode: DenoiserMode,
    val vadThreshold: Float,
)

/**
 * SNR-driven noise-reduction policy (ADR-0003): enables GTCRN on the VAD path only when SNR drops
 * below [noisyThresholdDb], with [holdSeconds] debounce and [deadZoneDb] hysteresis.
 */
class AutoTuner(
    private val noisyThresholdDb: Float = 16f,
    private val deadZoneDb: Float = 2f,
    private val holdSeconds: Float = 8f,
    private val defaultVadThreshold: Float = 0.6f,
) {
    var current: TuningDecision = TuningDecision(DenoiserMode.OFF, defaultVadThreshold)
        private set

    private var pendingMode: DenoiserMode? = null
    private var pendingSinceSec: Float = 0f

    fun update(snrDb: Float?, nowSec: Float): TuningDecision {
        if (snrDb == null) return current
        val desired = when (current.mode) {
            DenoiserMode.OFF -> if (snrDb < noisyThresholdDb) DenoiserMode.GTCRN_VAD else DenoiserMode.OFF
            else -> if (snrDb > noisyThresholdDb + deadZoneDb) DenoiserMode.OFF else DenoiserMode.GTCRN_VAD
        }
        if (desired == current.mode) {
            pendingMode = null
            return current
        }
        if (pendingMode != desired) {
            pendingMode = desired
            pendingSinceSec = nowSec
            return current
        }
        if (nowSec - pendingSinceSec >= holdSeconds) {
            current = TuningDecision(desired, defaultVadThreshold)
            pendingMode = null
        }
        return current
    }

    fun reset() {
        current = TuningDecision(DenoiserMode.OFF, defaultVadThreshold)
        pendingMode = null
        pendingSinceSec = 0f
    }
}
