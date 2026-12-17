# Real-time Japanese meeting transcription on Android — experiment report

## Summary

| Problem | Finding | Solution in Kaigi Script |
|---|---|---|
| Very quiet audio (-50 LUFS) | Gain is needed for VAD (raw audio misses a third of speech); ASR itself is level-insensitive | Causal speech-level AGC, up to +40 dB, soft limiter |
| Filtering out non-speech | Forced cuts at VAD max length and trimmed sentence ends cause most errors (27% -> 17% CER when fixed) | Silero segmenter with sustained trigger, smart split at quietest 100 ms, 0.2/0.4 s padding |
| Noise reduction | Neural denoising of the ASR input *always* hurt (+10-15 points CER, even at 5 dB SNR); denoising only the VAD input helps below ~16 dB SNR | Auto-tuner: measures SNR live, enables GTCRN for VAD only when noisy |
| Speech-to-text | `parakeet-tdt_ctc-0.6b-ja` is clearly best on device (17.2% CER / 13.8% kana-CER on eval excerpts; GPU Whisper-large-v3: 22.2%); it can stop early after a sentence end | Parakeet + tail recovery via token timestamps; SenseVoice Small and ReazonSpeech selectable as faster options |
| Speaker labels | CAM++ embeddings match larger models at 3-6x lower compute; far-field EER ~19% | Live online clustering + whole-meeting agglomerative refinement at stop, renamable speakers |
| Real-time performance | Final pipeline runs ~8x faster than real time on Snapdragon 865 (42.6 min in 311 s), no thermal throttling | Final text ~0.9 s after a phrase ends (median), live partials |

## 1. Evaluation method

- A silver reference was built across 8 excerpts (~8 min total) placed at quiet 0.5 s boundaries
  throughout the 42.6-minute recording by adjudicating GPU Whisper-large-v3, GPU kotoba-whisper-v2.0,
  ReazonSpeech, and `parakeet-ja` phrase by phrase. Differences of 1-3 points CER are within the
  noise of an 8-minute set.
- Metrics: **CER** after normalization (NFKC, punctuation and fillers removed, Arabic numerals ->
  kanji) and **kana-CER** (both sides converted to hiragana reading), plus **RTF** (processing time
  divided by audio time).
- Every candidate pipeline was evaluated as it runs live: VAD over the full recording, then each
  segment decoded separately.

## 2. Signal analysis (E01)

| Metric | Raw audio | After causal AGC | Offline EBU loudnorm (upper bound) |
|---|---:|---:|---:|
| Integrated loudness | -50.1 LUFS | -26.0 LUFS | -20.7 LUFS |
| Frame level p10 / p50 / p95 | -81.4 / -59.4 / -45.1 dBFS | -53.8 / -33.2 / -20.5 dBFS | -50.9 / -28.1 / -14.5 dBFS |
| Estimated SNR (p95 - p10) | ~36.3 dB | ~33.3 dB | ~36.4 dB |

The recording is **very quiet rather than very noisy**: typical speech sits around -55 dBFS,
distant speakers form a shoulder near -72 dBFS, and the noise floor sits near -82 dBFS. Gain is
therefore the primary front-end problem.

## 3. Gain and segmentation (E03)

Fixed ASR (`parakeet-ja`), padding 0.2 s / 0.4 s, Silero VAD:

| Preprocessing | VAD segments | Parakeet CER | ReazonSpeech CER |
|---|---|---:|---:|
| Raw | 528 (1,576 s speech) | 31.8% | 49.4% |
| Static +30 dB | 252 (2,230 s) | 24.0% | 43.3% |
| EBU loudnorm (offline upper bound) | 304 (2,191 s) | 18.8% | 38.2% |
| Causal speech AGC | 261 (2,239 s) | 27.4% | 44.1% |
| AGC -> GTCRN denoiser | 512 (2,012 s) | 30.6% | 42.8% |
| AGC -> DPDFNet-2 denoiser | 557 (1,621 s) | 31.9% | 39.2% |

Key findings:
1. **Gain before VAD is essential**: raw audio misses a third of speech.
2. **ASR is level-insensitive**: feeding AGC audio with loudnorm segment boundaries gives 13.6% CER,
   matching loudnorm audio. All gain-stage CER differences come from segmentation.
3. **Smart splitting**: 20-30% of segments hit a 15 s cap and were cut mid-word. Splitting segments
   longer than 20 s at the quietest 100 ms window in the second half cut CER from 27.4% to 16.8%.
4. **Pre/post padding (0.2 s / 0.4 s)** preserves quiet devoiced sentence endings with zero extra
   latency because VAD already waits 0.4 s of silence before closing a segment.
5. On clean audio, neural denoising hurts the best recognizer and worsens segmentation.

## 4. Japanese ASR model comparison (E04)

All on-device candidates via `sherpa-onnx` (int8 where available), AGC + Silero 0.7 + smart split
20 s + 0.2/0.4 s padding (PC CPU, 4 threads):

| Model | Size | CER | kana-CER | PC RTF (per speech-s) |
|---|---:|---:|---:|---:|
| **`parakeet-tdt_ctc-0.6b-ja`** (NeMo CTC) | 630 MB | **16.8%** | **14.2%** | 0.040 |
| **SenseVoice-small 2024-07-17** | 230 MB | 25.7% | 22.7% | 0.021 |
| whisper-turbo (int8) | 990 MB | 34.1% | 29.0% | 0.264 |
| **ReazonSpeech zipformer ja-en 2025-01** | 160 MB | 34.4% | 31.1% | 0.009 |
| Qwen3-ASR-0.6B (int8) | 950 MB | 37.6% | 30.5% | 0.170 |
| ReazonSpeech zipformer ja 2024-08 | 160 MB | 38.6% | 35.5% | 0.012 |
| whisper-small | 360 MB | 42.7% | 35.2% | 0.224 |
| moonshine-base-ja | 136 MB | 46.7% | 40.6% | 0.030 |
| moonshine-tiny-ja | 70 MB | 53.2% | 45.6% | 0.018 |
| dolphin-small CTC | 240 MB | 60.6% | 57.8% | 0.025 |
| whisper-base | 430 MB | 60.8% | 54.3% | 0.065 |
| Whisper-large-v3 (GPU reference) | — | 22.2% | 19.4% | — |
| kotoba-whisper-v2.0 (GPU reference) | — | 46.9% | 43.9% | — |

### 4.1 Streaming segmenter and tail recovery

`parakeet-ja` can stop emitting tokens after a sentence-final phrase followed by a pause, silently
dropping the remainder of a long segment. Checking token timestamps and recursively re-decoding
trailing audio longer than 2.0 s whose speech level (p90) is within 8 dB of the decoded prefix
(depth <= 3) eliminates this failure mode and stabilizes CER across VAD thresholds:

| Parakeet + AGC + streaming segmenter | Plain | + Tail recovery |
|---|---:|---:|
| Threshold 0.60 | 19.0% | **16.7%** |
| Threshold 0.65 | 20.9% | 18.5% |
| Threshold 0.70 | 17.9% | 18.3% |

## 5. Speaker identification (E06)

Measured using same-segment-half vs. random-pair cosine separability (AUC) and threshold sweeps
(`docs/measurements/audio-experiments/e06*.json`):

| Embedding model | AUC | PC embed RTF |
|---|---:|---:|
| 3D-Speaker ERes2Net-base | 0.859 | 0.017 |
| **3D-Speaker CAM++ zh/en advanced** | **0.856** | **0.006** |
| 3D-Speaker ERes2NetV2 | 0.854 | 0.039 |
| NeMo TitaNet-small | 0.834 | 0.006 |

CAM++ matches the best accuracy at 3-6x lower compute (far-field EER ~18.8% at cosine 0.555).
A clustering threshold of **0.40** with average-linkage agglomerative refinement at stop and
absorption of clusters under 2% of total speech yields 7-8 consistent speakers (0.83-0.85
half-consistency).

## 6. Automatic volume and noise reduction (E05)

Synthetic pink noise and time-reversed babble were mixed at 30/20/10/5 dB SNR
(`docs/measurements/audio-experiments/e05*.json`). Best CER per condition:

| Condition | Est. SNR | No NR | GTCRN -> VAD only | GTCRN (all) | DPDFNet-2 (all) |
|---|---:|---:|---:|---:|---:|
| Clean | 30.4 dB | **17.2%** | 20.2% | 32.0% | 31.6% |
| Pink 30 dB | 26.3 dB | **19.5%** | — | 34.9% | 33.8% |
| Pink 20 dB | 20.4 dB | **24.6%** | 26.7% | 39.5% | 41.5% |
| Pink 10 dB | 13.1 dB | 45.0% | **41.7%** | 52.6% | 55.6% |
| Pink 5 dB | 9.5 dB | 60.7% | **59.3%** | 70.7% | 71.2% |
| Babble 30 dB | 26.6 dB | **22.0%** | — | 33.9% | 33.9% |
| Babble 20 dB | 21.2 dB | **24.1%** | — | 40.8% | 44.2% |
| Babble 10 dB | 14.5 dB | 46.2% | **45.7%** | 68.3% | 67.3% |
| Babble 5 dB | 12.3 dB | 70.6% | **67.7%** | 86.6% | 84.7% |

Policy in `AutoTuner` (8 s hold time, 2 dB dead zone):
- Estimated SNR >= 16 dB -> Denoiser OFF, VAD threshold 0.6.
- Estimated SNR < 16 dB -> GTCRN on VAD path only, VAD threshold 0.6.

## 7. On-device results (Snapdragon 865, Android 12)

Full 42.6-minute meeting benchmark on phone CPU (4 threads unless noted):

| Configuration | CER | kana-CER | ASR RTF | Total RTF | Wall time |
|---|---:|---:|---:|---:|---:|
| `parakeet-ja` | 22.4% | 20.0% | 0.068 | 0.092 | 236 s |
| `parakeet-ja` (2 threads) | 22.4% | 20.0% | 0.101 | 0.127 | 324 s |
| SenseVoice Small | 25.8% | 23.7% | 0.044 | 0.069 | 176 s |
| ReazonSpeech ja-en | 36.0% | 32.3% | 0.032 | 0.059 | 152 s |
| **Final app** (`parakeet-ja`, tail recovery, auto-tuner, CAM++ + refinement) | **17.2%** | **13.8%** | 0.095 | 0.122 | 311 s |

Live paced latency (5-minute slice, adaptive partial interval `max(1 s, 0.5 * segment_len)`):
- Final text after segment close: p50 **0.45 s** / p90 **1.04 s** / max **1.80 s** (~0.9 s median
  after speech stops including 0.4 s VAD silence wait).
- Adaptive partial scheduling reduced partial-decoding RTF from **0.34** down to **0.07** (5x).
