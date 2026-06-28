# Release Checklist

Use this checklist before publishing a GitHub release or distributing an APK beyond local testing.

## Repository Hygiene

- Confirm `.gitignore` excludes Android build outputs, Gradle caches, local Python virtualenvs, and sample/private audio files.
- Make sure no personal recordings, generated reports, APKs, or signing keys are committed.
- Make sure no signing keys, passwords, or local SDK paths are committed.
- Run `./gradlew testDebugUnitTest`.
- Run `./gradlew assembleDebug`.

## Android Build

- Verify `versionName` and `versionCode` in `app/build.gradle.kts`.
- Install the APK on a clean device or emulator.
- Start a small analysis and confirm it completes.
- Start and cancel an analysis to confirm WorkManager cancellation behaves correctly.
- Check English and Vietnamese UI basics.

## Large File Smoke Test

- Test at least one multi-hour MP3 or M4A.
- Confirm progress updates are useful and not flooding notifications.
- Confirm the app remains responsive while analysis is running.
- Confirm deleting an analysis removes generated files but does not delete the source audio.

## Play Store Preparation

These are not required for internal sideloading, but should be completed before public distribution:

- Add release signing configuration outside source control.
- Add final launcher icons and store artwork.
- Add backup exclusions for generated analysis files.
- Prepare Play Store privacy disclosures.
- Review foreground service and notification permission messaging.
- Expand device and codec testing.
