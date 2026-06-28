# Privacy

Gate Pulse is designed as an offline Android audio analysis app.

## Data Processing

- Audio files are selected by the user through Android's system file picker.
- Analysis runs locally on the Android device.
- The app does not intentionally upload audio, reports, clips, settings, or metadata to any server.
- The app does not include analytics, advertising SDKs, or cloud integrations.

## Local Data

Gate Pulse stores analysis metadata in a local Room database and generated artifacts in app-private storage.

Generated artifacts may include:

- JSON reports
- CSV feature and score files
- WAV event clips
- decoded PCM cache files

Deleting an analysis in the app deletes generated artifacts and metadata for that analysis. The original source audio file is not deleted.

## Permissions

Gate Pulse may request:

- access to user-selected audio files through Android's Storage Access Framework
- notification permission on Android 13+ so long-running analysis can show foreground progress

## Network

Gate Pulse is intended to work without network access. If future versions add network functionality, this privacy document should be updated before release.
