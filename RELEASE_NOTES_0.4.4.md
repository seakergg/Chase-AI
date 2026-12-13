# CHASE AI 0.4.4 — Development Preview

## Build and validation fixes
- Fixed the Automation Android manifest merge by explicitly replacing the base application label in the Automation flavor manifest.
- Updated the repository validation script to check the current Standard/Automation Android flavor artifacts and the actual Automation manifest location.
- Updated preview packaging assertions to match the current CI artifact names and Windows single-file workflow.
- Kept the Standard edition free of the AccessibilityService declaration; the Automation edition remains separate and opt-in.

## Version
- Android: versionCode 7 / versionName 0.4.4.
- Windows: 0.4.4.
- Repository package metadata: 0.4.4.

## Important
The Standard APK does not contain the cross-app AccessibilityService. The Automation edition requires the user to enable Android Accessibility settings. This packaging separation does not guarantee Play Protect approval. Do not disable Play Protect to install the app.

Android debug APKs are CI test builds. Unsigned release APKs are validation artifacts and are not ready for public distribution until release signing is configured. The Windows installer remains unsigned. No physical-device validation is implied by a successful CI build.
