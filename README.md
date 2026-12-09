# CorinTv — Entertainment, Uninterrupted

**CorinTv** is a fast, modern Android streaming, downloading, and media discovery application built with **Kotlin**, **Jetpack Compose (Material 3)**, **Media3 ExoPlayer**, **Room**, and **Firebase (Google Sign-In, Authentication & Cloud Firestore)**, styled in a custom **Obsidian Black, Crimson Red & Rose-Gold** cinema palette.

---

## Key Features

- **Unified Cinema Catalog & Grouped Search**:
  - Browse trending Movies, Popular Series, Asian Dramas, and Anime with rich metadata, cast, ratings, and episode guides.
  - Multi-source grouped search with instant per-provider filter pills (`All sources`, `Castle TV`, `MovieBox (Web)`, `StreamPlay`, `HDHub4u`, `AniVortex`, `VegaMovies`, `Cinemeta`, `AniList`).
- **Extension Market (`CloudStream`, `Nuvio` & `Stremio`)**:
  - Pre-wired support for community repositories from [nuvioplugin.com](https://nuvioplugin.com/) and [cloudstreamrepo.com](https://cloudstreamrepo.com/), plus Stremio HTTP+JSON add-ons.
  - 1-tap install/uninstall for individual providers or entire repositories, with automatic sandboxed JavaScript stream resolution.
- **Landscape-First Media3 Cinema Player**:
  - Automatic landscape orientation with multi-quality stream selection (`4K` / `1080p` / `720p` / `480p` / `360p` or lowest-first data-saver ordering).
  - Multi-audio language track selector, embedded & external OpenSubtitles v3 track switcher, playback speed control, aspect-ratio modes (`Fit`, `Fill`, `Zoom`), and Picture-in-Picture (PiP).
- **Smart Offline Downloads**:
  - Background WorkManager downloader with quality preference matching, storage metering, and configurable auto-cleanup expiry (`24h`, `48h`, `7d`, or `Never`).
- **Cloud Sync & Guest Mode**:
  - **Sign in with Google** (via Jetpack `CredentialManager`) synchronizes profiles, watchlists, continue-watching progress, and installed extensions across devices using **Firebase Authentication** and **Cloud Firestore**.
  - **Guest Mode** stores all profiles, watchlists, and extensions locally on-device using **Room** and **DataStore**.

---

## Automated GitHub Actions Build (`.github/workflows/android-build.yml`)

This repository includes a ready-to-use GitHub Actions workflow at [`.github/workflows/android-build.yml`](.github/workflows/android-build.yml) that automatically builds signed **Debug** and **Release** APKs on every push to `main`/`master`, on pull requests, on `v*` tags, or manually via **Actions → CorinTv Android CI & Release APK Build → Run workflow**.

### Why Google Sign-In, Firebase Auth & Firestore Work Out of the Box

Google Sign-In (`GetSignInWithGoogleOption` via Jetpack `CredentialManager`) requires the APK's signing certificate **SHA-1 / SHA-256 fingerprint** to match the OAuth 2.0 Android client registered in Firebase (`app/google-services.json`).

- **Application ID**: `com.aistudio.corintv.kxrvmp`
- **Firebase Project ID**: `unified-skein-440719-s9`
- **Registered Certificate SHA-1**: `C0:47:92:C6:B9:2E:19:78:F9:99:F9:43:41:A4:77:17:80:E1:67:EB`
- **Registered Certificate SHA-256**: `CA:6E:5E:66:33:80:8F:F7:59:B0:B3:66:24:31:5A:E2:1F:F1:D1:E1:12:4A:E7:2F:74:89:A1:70:C8:B4:E0:E2`

During each GitHub Actions run, the workflow automatically:
1. Decodes `debug.keystore.base64` (committed in the repository root) into `debug.keystore` (or generates a fallback keystore if omitted).
2. Clones that exact Firebase-registered key into `my-upload-key.jks` (`alias = upload`) when no custom release keystore secret is set.
3. Uses `app/google-services.json` from the repo—or automatically restores it from the optional GitHub Secret **`GOOGLE_SERVICES_JSON`** (paste the raw contents of `app/google-services.json` into **Repo Settings → Secrets and variables → Actions → New repository secret**) if GitHub push protection omits `app/google-services.json`.
4. Builds both **`CorinTv-debug-signed.apk`** and **`CorinTv-release-signed.apk`** so **Sign in with Google**, **Firebase Auth**, and **Cloud Firestore** work immediately after installing either APK.

---

## How to Download Your Built APK from GitHub

1. Push your code to GitHub and open the **Actions** tab in your GitHub repository.
2. Select the **CorinTv Android CI & Release APK Build** workflow.
3. Click **Run workflow** (or select the latest completed commit run).
4. Scroll to the **Artifacts** section at the bottom of the run summary and download **`CorinTv-Signed-APKs`**, which contains:
   - `CorinTv-release-signed.apk` (recommended for everyday installation)
   - `CorinTv-debug-signed.apk`
5. You can also check **"Publish a GitHub Release with signed APKs"** when running the workflow manually (or push a tag like `git tag v1.0.0 && git push origin v1.0.0`) to publish the APKs directly to your repository's **Releases** page.

---

## Optional: Using Your Own Custom Release Keystore

By default, zero GitHub Secrets are required because the workflow uses the Firebase-registered certificate from `debug.keystore.base64`.

If you ever create a new custom production keystore (`my-upload-key.jks` with key alias `upload`), follow these two steps so Google Sign-In continues to work:

1. **Add the new keystore's SHA-1 & SHA-256 to Firebase**:
   - Run:
     ```bash
     keytool -list -v -keystore my-upload-key.jks -alias upload
     ```
   - In the [Firebase Console](https://console.firebase.google.com/) → **Project Settings** → **Your apps (`com.aistudio.corintv.kxrvmp`)**, click **Add fingerprint**, paste both the **SHA-1** and **SHA-256** fingerprints, and re-download `google-services.json` into `app/google-services.json`.
2. **Add your keystore secrets in GitHub**:
   - In your GitHub repo, go to **Settings → Secrets and variables → Actions** and add:
     - `RELEASE_KEYSTORE_BASE64`: Base64-encoded contents of your `my-upload-key.jks` (`base64 -w 0 my-upload-key.jks`)
     - `STORE_PASSWORD`: Your keystore password
     - `KEY_PASSWORD`: Your key password for alias `upload`

---

## Building Locally

### Prerequisites
- **JDK 21**
- **Android SDK** (`compileSdk 36.1`, `minSdk 24`)

### Commands

```bash
# 1. Restore the Firebase-registered signing keystore
base64 -d debug.keystore.base64 > debug.keystore

# 2. Build the signed Debug APK
./gradlew assembleDebug

# 3. Run unit & Robolectric tests
./gradlew :app:testDebugUnitTest
```

The generated APK will be output to `app/build/outputs/apk/debug/app-debug.apk`.
