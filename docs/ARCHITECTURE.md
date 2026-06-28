# Gate Pulse Android Architecture

This document is the self-contained technical reference for future contributors and coding agents. The Android codebase does not require the original Python reference project.

## Goals

Gate Pulse is a fully offline Android app for reviewing long audio recordings and surfacing acoustically unusual periods. The app is optimized for local/private analysis rather than cloud processing.

Core guarantees:

- Audio stays on the device.
- The original source file is not modified.
- Generated reports and clips are stored in app-private storage.
- Long analyses run through WorkManager foreground work.
- Decoded audio is stored on disk and read in chunks/frames rather than loaded as one full decoded array.

## App Modules

```text
app/src/main/java/com/terin/gatepulse/
├── GatePulseApplication.kt       Notification channel and app database singleton
├── MainActivity.kt               Compose UI, navigation, file picker, report playback
├── analysis/
│   ├── AnalysisModels.kt         Settings, frame/event models, label/time helpers
│   ├── NativeAudioDecoder.kt     MediaExtractor/MediaCodec decode to 16 kHz mono PCM
│   ├── MathUtils.kt              Feature extraction, FFT, robust statistics
│   └── AnalysisEngine.kt         End-to-end analysis pipeline and report export
├── data/
│   ├── AppDatabase.kt            Room database and migrations
│   ├── AppSettings.kt            DataStore preferences
│   ├── Dao.kt                    Room DAOs
│   └── Entities.kt               Room entities and status enum
└── worker/
    └── AnalysisWorker.kt         Foreground WorkManager worker
```

## Storage

Analysis metadata is stored in Room. User preferences are stored in DataStore.

Generated artifacts are stored in app-private storage:

```text
filesDir/analyses/<analysis-id>/
├── report.json
├── features.csv
├── scores.csv
├── clips/
│   └── event_NNN.wav
└── cache/
    └── decoded_s16le_16k_mono.pcm
```

Deleting an analysis removes this generated directory and the database rows. It does not delete the original source audio.

## Input Formats

The app accepts:

- `.m4a`
- `.mp3`
- `.wav`
- `.aac`

Decoding uses Android `MediaExtractor` and `MediaCodec`. Decoded output is converted to mono 16-bit PCM at 16 kHz and written to disk.

Known codec limitation: the decoder currently assumes 16-bit PCM output from device codecs. Some devices/codecs may need additional float PCM handling in the future.

## Analysis Pipeline

`AnalysisEngine.analyze()` orchestrates the pipeline:

1. Validate source file extension.
2. Decode source audio to `cache/decoded_s16le_16k_mono.pcm`.
3. Read overlapping frames from the PCM cache.
4. Extract acoustic features per frame.
5. Write `features.csv`.
6. Compute robust anomaly scores.
7. Apply auto or manual threshold.
8. Write `scores.csv`.
9. Merge abnormal frames into events.
10. Rank events by maximum score.
11. Keep only `topN` events.
12. Export per-event WAV clips.
13. Write `report.json`.
14. Persist Room event rows and complete the analysis.

Cancellation is cooperative. The worker passes `shouldContinue` into the decoder, feature loop, and clip exporter so WorkManager cancellation can stop large jobs.

## Default Analysis Settings

Defaults live in `AnalysisSettings` and app settings:

| Setting | Default |
|---------|---------|
| Window | `1.0` second |
| Hop | `0.5` seconds |
| Merge gap | `3.0` seconds |
| Minimum event duration | `0.5` seconds |
| Pre-roll | `2.0` seconds |
| Post-roll | `3.0` seconds |
| Top N | `50` |
| Threshold | `-1.0` for auto |
| Sample rate | `16000` Hz |

`Top N` caps the number of events/clips in a report. Events are ranked by peak anomaly score before this cap is applied.

## Feature Extraction

Each frame produces a `FrameFeatures` record:

| Feature | Description |
|---------|-------------|
| `rms` | Root mean square energy |
| `logRms` | `20 * log10(rms + EPS)` |
| `peak` | Maximum absolute amplitude |
| `crestFactor` | `peak / rms`, or `0` when RMS is near zero |
| `zcr` | Zero-crossing rate |
| `spectralCentroid` | Frequency center of mass |
| `spectralBandwidth` | Weighted standard deviation around centroid |
| `spectralFlatness` | Geometric mean / arithmetic mean of power spectrum |
| `spectralRolloff` | Frequency below which 85% of energy falls |
| `spectralFlux` | Positive spectral change from previous frame |

FFT is implemented locally in `MathUtils.kt` to avoid adding a signal-processing dependency.

## Scoring

The analyzer assumes most frames are background. For each scoring feature, it computes a median and MAD baseline:

```text
robustZ(value) = abs(value - median) / MAD
```

Raw anomaly score:

```text
0.40 * logRmsZ
+ 0.25 * spectralFluxZ
+ 0.20 * peakZ
+ 0.15 * mean(centroidZ, flatnessZ, zcrZ, bandwidthZ)
```

Scores are smoothed with a median window of width 3.

Auto-threshold uses the higher of:

- 95th percentile of smoothed scores
- median + `4 * MAD` of smoothed scores

Manual threshold is used when `threshold >= 0`.

## Event Merging And Labels

Frames above threshold are marked abnormal and merged by time. Gaps up to `mergeGapSec` are bridged. Events shorter than `minEventSec` are discarded.

Heuristic label hints:

| Label | Rule shape |
|-------|------------|
| `sharp_transient` | Short high-crest/high-peak events or short high-flux events |
| `sustained_activity` | Longer events with elevated RMS |
| `mechanical_or_impact_like` | Peak + flux spike in a short event |
| `ambient_change` | Low flatness or high centroid |
| `uncertain` | Fallback for anomalous events that do not match above rules |

These labels are hints for review, not trained classifications.

## Worker And Progress

`AnalysisWorker` runs analysis in foreground WorkManager work. It updates:

- foreground notification progress
- Room status
- Room status message

Progress updates are throttled to avoid flooding Android's notification service during large decodes.

Progress ranges:

- `5%..30%`: decoding
- `32%..65%`: feature extraction
- `66%+`: scoring/export
- `100%`: completed

## UI

`MainActivity.kt` owns the Compose UI:

- Home screen
- Analyses list with progress, cancel, and delete
- Settings screen
- Help/About pages
- Audio Activity Report

Report playback uses Media3 ExoPlayer. The active clip is highlighted and displays playback progress.

## Localization

User-facing strings belong in:

- `app/src/main/res/values/strings.xml`
- `app/src/main/res/values-vi/strings.xml`

Runtime language switching is handled in Compose with a localized context wrapper.

## Testing

Run:

```bash
./gradlew testDebugUnitTest
```

Current tests cover:

- timecode formatting
- median/MAD
- feature extraction
- friendly label text

Useful future tests:

- Room migration tests
- WorkManager cancellation tests
- decoder behavior on representative MP3/M4A/WAV/AAC files
- large-file progress throttling tests
