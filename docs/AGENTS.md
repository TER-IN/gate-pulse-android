# Gate Pulse Android - Agent Reference

## Project Structure

- `app/` is the native Android app.
- `app/src/main/java/com/terin/gatepulse/analysis/` contains the Kotlin audio pipeline.
- `app/src/main/java/com/terin/gatepulse/data/` contains Room metadata and DataStore settings.
- `app/src/main/java/com/terin/gatepulse/worker/` contains the WorkManager foreground analysis worker.
- `docs/ARCHITECTURE.md` is the self-contained technical reference for future contributors and coding agents.

## Architecture

Gate Pulse is offline-only. The UI selects audio through Android Storage Access Framework and persists read permission for the source URI. Analysis metadata is stored in Room. User preferences are stored in DataStore. Long-running analysis runs through WorkManager with a foreground notification.

Generated analysis artifacts live under app-private storage:

`filesDir/analyses/<analysis-id>/`

Each run writes `report.json`, `features.csv`, `scores.csv`, `clips/*.wav`, and `cache/decoded_s16le_16k_mono.pcm`.

## Analysis Pipeline

The Kotlin pipeline is documented in `docs/ARCHITECTURE.md` and works as follows:

1. Decode source audio with Android MediaExtractor/MediaCodec.
2. Resample/downmix decoded PCM to mono 16 kHz on disk.
3. Read overlapping frames from the PCM cache.
4. Extract RMS, log RMS, peak, crest factor, ZCR, spectral centroid, bandwidth, flatness, rolloff, and flux.
5. Estimate feature medians and MAD values.
6. Compute weighted anomaly scores and median smooth them.
7. Use auto threshold unless a manual threshold is set.
8. Merge abnormal frames into events.
9. Rank/filter events.
10. Export JSON, CSV, and WAV clips.

The decoded audio is not loaded as one array. Frame reads seek through the disk cache so multi-GB source files remain memory bounded.

## Build

Install a JDK and Android SDK, then run:

```bash
./gradlew assembleDebug
```

The debug APK is produced at:

`app/build/outputs/apk/debug/app-debug.apk`

Install on a connected device:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release builds should add signing config, Play Store privacy text, and final launcher artwork before publication.

## Tests

Run JVM tests:

```bash
./gradlew testDebugUnitTest
```

The initial tests cover timecodes, robust statistics, feature extraction, and label text. Future tests should add Room migration coverage, WorkManager cancellation coverage, and small synthetic audio fixtures with tolerances for FFT/resampling differences.

## Localization

User-facing strings live in:

- `app/src/main/res/values/strings.xml`
- `app/src/main/res/values-vi/strings.xml`

Add new UI text there before hardcoding it in Compose.

## Settings Defaults

Analysis defaults are in `AnalysisSettings`:

- window `1.0`
- hop `0.5`
- merge gap `3.0`
- minimum event `0.5`
- pre-roll `2.0`
- post-roll `3.0`
- top N `50`
- threshold `-1.0` for auto

App preferences are in `AppSettings`.

## Known Limitations

- MediaCodec output is assumed to be 16-bit PCM for v1. Some devices/codecs may need float PCM handling.
- Resampling uses nearest-neighbor selection to stay dependency-free; parity can improve with a higher-quality local resampler.
- Runtime language switching is applied through a localized Compose context wrapper.
- Advanced analysis settings are saved as defaults in Settings and snapshotted into each new analysis.

## Future Play Store Preparation

- Add signed release configuration and app icons.
- Add backup exclusions for generated analysis files.
- Add notification permission education for Android 13+.
- Expand device/codec testing with large m4a/mp3/wav/aac samples.
- Add instrumented SAF and WorkManager cancellation tests.
