# Food Log Public

**[Download the latest signed APK](https://github.com/Farmfield/Food-Log-Android-Public/releases/latest)** · [Changelog](CHANGELOG.txt)

Farmfield-VFX maintains this project independently. You're welcome to clone, fork, modify and redistribute it under the [MIT license](LICENSE). This repository does not accept external contributions, pull requests or issue submissions.

Open-source Android app for logging **one-off meals** straight to Google Health Connect. Describe a meal, attach a photo from the camera or library, or do both; ChatGPT estimates calories and macros for the whole portion, then shows an editable breakdown card. Nothing is written to Health Connect until you approve it.

- **Package:** `se.farmfield.foodlog.public`
- **App label:** Food Log Public
- **Version:** 1.0.1 (versionCode 2)
- **Requires:** Android 14+ (API 34) with platform Health Connect
- **Language:** Java with native Android views
- **Shared UI:** `android-ui-shared/` (vendored from the Android Design Scheme)
- **Binary:** universal pure-Java APK, no native libraries, no ABI splits, no Google Play services dependency

Food Log Public is a separate edition with its own package id, so it can be installed alongside the private Food Log app.

## Features

- **One-off meal composer:** type a description, attach up to three photos using the camera or the Android photo picker, or combine both. Photos are rotated by EXIF, downscaled and re-encoded on the phone before upload. The description field caps at eight lines and scrolls its own text on drag, so earlier lines stay reachable while editing.
- **ChatGPT estimate:** send the description and photos to your own ChatGPT account and receive one nutrition estimate for the whole meal: name, portion, meal type, calories, carbs, protein, fat, sugar, fiber and brief assumptions. Estimates are JSON-validated before display.
- **Review before writing:** the estimate opens as an editable breakdown card with AI-draft labeling. Change the meal type, edit any value, discard, or tap **Add to Health Connect**. Nothing is uploaded to Health Connect before you approve.
- **Health Connect write and read-back:** the approved meal is written as a `NutritionRecord` and read back to confirm the name, meal type, calories, every nutrient and timestamp. The **Today** card shows the day's total and entries from Health Connect; entries written by Food Log Public can be removed there, while records from other apps must be managed in Health Connect.
- **Safe retries and recovery:** each save is journaled by client record ID before writing. An unconfirmed save is never presented as discarded—the app warns that the meal may already be in Health Connect, keeps the recovery journal, and directs you to check Today. **Verify save** only reads Health Connect. If the record is missing, **Retry save** checks again and reuses the original ID and timestamp. Pending drafts are protected against edits and replacement.
- **Survives interruptions:** estimate and save operations run in an app-scoped session, so rotation, theme changes and temporary tab switches do not lose an in-flight request or its result. Photo imports and ChatGPT settings operations also survive activity recreation. Saving an earlier estimate preserves newer composer input.
- **Appearance:** dark, light and system themes, with dark as the designed default; dialogs and system-bar icons follow the palette.
- **App icon:** purple top-left to bottom-right fade with a white fork, plate and knife glyph.

## ChatGPT connection

The ChatGPT card in **Settings** follows the Android Design Scheme single-card pattern:

- **Connect ChatGPT**, **Test connection**, **Disconnect** and **Cancel**.
- **Model picker** read from the models available to the signed-in account, plus **Refresh model list**.
- **Thinking level** chips: High, Medium, Low, Model default.
- Long credential and model notes folded into a **Details** row.

**GPT 6.1 Luna (`gpt-6.1-luna`) is the default model.** Automatic prefers GPT 6.1 Luna, then another Luna model, then smaller models. An explicit unavailable choice is never switched silently; choose another model or Automatic in Settings. If the connected account does not offer 6.1 Luna, refresh the model list and choose a Luna model the account does offer, or Automatic.

Sign-in uses OpenAI's experimental personal-project OAuth flow. Android keeps each app's session separate; tokens are encrypted at rest with an Android Keystore AES-GCM key and used to authenticate requests to OpenAI. No API key is embedded in the APK. Sign-in, connection tests and model refreshes also contact OpenAI; there is no background ChatGPT work. The model catalog is cached for the session after the first fetch, and estimates allow up to 8,192 output tokens with a clear message if the model stops at the output limit.

## Install from GitHub Releases

1. Open the [Releases](https://github.com/Farmfield/Food-Log-Android-Public/releases) page and download the APK from the latest release (`food-log-public-<version>.apk`), or use the `.sha256` file alongside it to verify the download.
2. Allow installation from unknown sources for your browser or file manager if Android asks.
3. Open the APK to install. The package id `se.farmfield.foodlog.public` is separate from the private build, so both can be installed on the same phone.
4. On first launch, allow nutrition access for Health Connect, then connect ChatGPT in **Settings**.

### Release signing

Releases are signed with a persistent release key held by the maintainer and supplied to CI through encrypted GitHub Actions repository secrets (`FOODLOG_KEYSTORE_BASE64`, `FOODLOG_KEYSTORE_PASSWORD`, `FOODLOG_KEY_ALIAS`, `FOODLOG_KEY_PASSWORD`, `FOODLOG_SIGNER_SHA256`). The release workflow refuses to build if any signing secret is missing or malformed, and runs the APK verifier with `-RequireExpectedSigner`, rejecting any APK whose signing certificate does not match the 64-hex `FOODLOG_SIGNER_SHA256`. The release signing key is not included in the repository.

Debug builds (`:app:assembleDebug`) remain signed with the developer's local debug keystore and are for development only.

## Build from source

Requirements: JDK 17, Android SDK platform 35 and build-tools 35. Gradle wrapper 8.10.2 is included.

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
```

On macOS/Linux:

```bash
chmod +x gradlew
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Verify identity, version, universal (no native libraries) and signature with:

```powershell
pwsh -File tools/verify-apk.ps1
```

Android SDK location is taken from `ANDROID_SDK_ROOT` / `ANDROID_HOME` or a local (git-ignored) `local.properties` with `sdk.dir=...`.

### Building a signed release locally

Set the same four signing environment variables used by the release workflow (`FOODLOG_KEYSTORE_PATH`, `FOODLOG_KEYSTORE_PASSWORD`, `FOODLOG_KEY_ALIAS`, `FOODLOG_KEY_PASSWORD`) and run `./gradlew :app:assembleRelease`. Verify with `pwsh -File tools/verify-apk.ps1 -Apk app/build/outputs/apk/release/app-release.apk -ExpectedSignerSha256 <sha256> -RequireExpectedSigner`. Forks that want to publish their own releases must configure their own keystore secrets; the upstream signing key is not included in the repository.

## Privacy and data handling

- **No analytics, no ads, no tracking, no backend server.**
- **ChatGPT (optional):** talks only to OpenAI endpoints using your own account. Only the meal description and attached photos you submit are sent, and only when you tap **Estimate**. Tokens are encrypted with Android Keystore.
- **Photos:** stay in the app's private cache. Photos older than two days are cleaned up. Nothing is uploaded anywhere else.
- **Health Connect:** used only for the nutrition permissions you grant (read and write). Food Log Public writes only meals you approve and never edits or deletes records owned by other apps.
- **Local state:** the current draft and save journal are stored in app-private preferences; uninstalling the app removes them. Android cloud backup is disabled.
- **Internet permission:** used only for the optional ChatGPT requests.

## Requirements and compatibility

- Android 14 (API 34) or newer with Health Connect available. The app uses platform `android.health.connect` APIs (compile/target SDK 35).
- Pure Java with native Android views. No NDK, no native libraries, no ABI splits: the single APK is universal across Android 14+ phones (ARM64, x86_64, etc.).
- No Google Play services libraries are included.

## Repository layout

```
app/src/main/java/se/farmfield/foodlog/
  MainActivity.java          composer, estimate review, Today list, settings host
  FoodLogApp.java            app-scoped connection, store, executors and session
  MealSession.java           estimate/save orchestration that survives activity recreation
  ChatGptSettings.java       single-card ChatGPT connection and model UI
  MealEstimate.java          validated model output and editable draft
  EstimatePrompt.java        task prompt and JSON schema
  NutritionStore.java        Health Connect nutrition read/write/delete and journal
  PhotoStore.java            camera/gallery import and JPEG data URLs
  ScrollableEditText.java    internally scrolling description field
  AppSettings.java           theme and saved-estimate preferences
  Ui.java                    theme-aware shared-component facade
  chatgpt/                   OAuth, model selection, streaming response parser
android-ui-shared/se/farmfield/healthui/SharedUi.java    vendored shared design-system UI
app/src/main/res/                                        layout resources, icons, adaptive icon
app/src/test/java/...                                    JUnit + Robolectric unit tests
design/                                                  icon source and preview
tools/verify-apk.ps1                                     APK identity/version/universal/signature check
.github/workflows/                                       CI and signed tagged release workflows
```

## Testing

`.\gradlew.bat :app:testDebugUnitTest` runs JUnit and Robolectric tests covering estimate parsing and validation, model selection and response streaming, incomplete-response reasons, cancellation notification, ChatGPT settings card and folding, theme defaults and palette switching, draft handling and recreation, save-disabled states, late Health Connect callbacks, post-save composer clearing, scrollable description field, EXIF orientation transforms including transpose/transverse, journal state and pruning, and UI flows.

### Manual test notes

- The description field is verified on the Android emulator: with more than eight lines, dragging inside the field scrolls its own text, and tapping places the caret and opens the keyboard.
- A full save, read-back confirmation, conflict rejection on an edited retry, and safe discard of an already-saved draft were exercised against platform Health Connect.

## Credits and design

- UI follows the **Android Design Scheme** dark card visual language; `android-ui-shared/` is the vendored `SharedUi` component set.
- Health Connect, Zepp, Amazfit and OpenAI are trademarks of their respective owners. This project is not affiliated with or endorsed by them. The ChatGPT integration is unofficial and may change.
- Created by Farmfield-VFX.

## License

MIT — see [LICENSE](LICENSE).
