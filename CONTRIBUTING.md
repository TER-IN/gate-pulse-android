# Contributing

Gate Pulse is currently a small Android-first project. Contributions should keep the app offline, local-first, and conservative with user data.

## Development Setup

1. Install JDK 17.
2. Install Android Studio or Android SDK command-line tools.
3. Clone the repository.
4. Build with:

   ```bash
   ./gradlew assembleDebug
   ```

5. Run tests with:

   ```bash
   ./gradlew testDebugUnitTest
   ```

## Guidelines

- Keep audio processing on-device.
- Do not add cloud services, analytics, or advertising SDKs without an explicit privacy review.
- Add user-facing text to Android string resources instead of hardcoding it in Compose.
- Keep generated analysis files out of Git.
- Prefer focused tests for analysis math, persistence changes, and worker behavior.
- For large-file behavior, avoid loading full decoded audio into memory.

## Architecture Reference

Use [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) as the self-contained technical reference for the Android implementation and analysis algorithm.
