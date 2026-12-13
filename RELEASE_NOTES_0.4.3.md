# CHASE AI 0.4.3 — Development Preview

## Android security-focused packaging update
- Split Android into two product flavors.
- Standard edition omits the AccessibilityService declaration and does not offer cross-app screen automation.
- Automation edition retains the opt-in AccessibilityService and screen automation, under a separate application ID.
- Both editions retain the CHASE AI brand and can be installed side by side.
- Android CI now builds installable debug APKs for both editions and unsigned release APKs for validation.

## Important
This packaging change reduces the sensitive capabilities present in the Standard APK. It does not guarantee Play Protect approval. Google Play Protect independently evaluates app behavior, reputation and permissions. Do not disable Play Protect to install the app; if Standard is still blocked, use the official Google Play Protect review/appeal flow.

Debug APKs are CI test builds signed with the CI debug key. Release APKs remain unsigned until a stable release signing key is configured. No physical Moto G15 validation has been completed.

## Version
- Android: versionCode 6 / versionName 0.4.3.
- Windows: remains 0.4.2.
