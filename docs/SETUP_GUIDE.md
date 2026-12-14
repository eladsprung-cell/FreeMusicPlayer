# FreeMusicPlayer: step-by-step setup guide (beginner friendly)

Everything here is **free**. At no point should you enter a credit card. If any website asks for one,
stop: you are on the wrong page or plan.

You'll do this once:

1. Install the tools
2. Put the project on GitHub (public repo, used for updates)
3. Get the free API keys
4. Set up Firebase (free Spark plan) for sign-in, sync and announcements. This step is optional.
5. Create your release keystore (your app's "signature")
6. Build the signed APK and install it

Then for every new version: **"Publishing an update"** at the end.

> Without steps 3 and 4 the app still works. Audius, Internet Archive, ccMixter, radio and Apple
> podcast search need no key. You just get fewer sources and no sign-in.

---

## 1. Install the tools

1. Download and install **Android Studio** (free) from https://developer.android.com/studio.
2. Open it once and let it download the Android SDK. Accept the licences.
3. Install **Git** from https://git-scm.com/downloads (Windows: keep the default options).

## 2. Put the project on GitHub

> **Already done for you:** the project is at https://github.com/eladsprung-cell/FreeMusicPlayer (public), and the
> app already checks that repo for updates. To get it on your computer, run
> `git clone https://github.com/eladsprung-cell/FreeMusicPlayer.git` (or in Android Studio: **File → New → Project from
> Version Control** and paste that URL). Then skip to item 5 below (`local.properties`).
> Items 1–4 are only needed if you ever start a new repo from scratch.

1. Create a free account at https://github.com.
2. Click **+ → New repository**. Name it `FreeMusicPlayer` and choose **Public**. Releases must be
   public so the app can download updates without a password. Click **Create repository**.
3. On your computer, open a terminal in the `FreeMusicPlayer` folder (in Android Studio:
   **View → Tool Windows → Terminal**) and run the commands below, replacing `YOUR-NAME` with your GitHub username:

```bash
git init
```

```bash
git add .
```

```bash
git commit -m "First version"
```

```bash
git branch -M main
```

```bash
git remote add origin https://github.com/YOUR-NAME/FreeMusicPlayer.git
```

```bash
git push -u origin main
```

`.gitignore` already keeps `local.properties` and your keystore (`*.jks`) out of GitHub, so your
secrets never get uploaded. `app/google-services.json` *is* stored in the repo on purpose: it only
identifies your Firebase project (it is inside every APK anyway), and your data stays protected by the
Firestore rules.

4. Open the project in Android Studio with **File → Open** and pick the `FreeMusicPlayer` folder.
5. Copy `local.properties.example` to `local.properties` (same folder). Android Studio may already have created
   `local.properties` with `sdk.dir=...`. Keep that line and add the others from the example.
   Set `GITHUB_REPO=YOUR-NAME/FreeMusicPlayer`.

## 3. Get the free API keys

Put each value in `local.properties`.

### Jamendo (`JAMENDO_CLIENT_ID`): ~600k Creative Commons tracks
1. Go to https://devportal.jamendo.com and create a free account.
2. Click **"Create a new application"** (or "My applications → Add"). Name: FreeMusicPlayer. Website: your
   GitHub repo URL. Usage: non-commercial.
3. Copy the **Client ID** into `JAMENDO_CLIENT_ID=`. You don't need the client secret.
4. Jamendo's free API is for **non-commercial** apps, which this one is. Every user of your app shares
   the same client ID. If you ever get thousands of users you might hit Jamendo's monthly request limit.
   Searches will then just skip Jamendo, and all other sources keep working.

### Audius (`AUDIUS_API_KEY`): optional but recommended
1. Go to https://api.audius.co/plans and click **Create API Key** on the **Free** plan
   (10 requests/second, 500,000 requests/month, no card).
2. Copy the **API Key** into `AUDIUS_API_KEY=`.
3. **Never** put the "Bearer Token" in the app. It's for servers only, and the app doesn't need it.

### Podcast Index (`PODCASTINDEX_KEY`, `PODCASTINDEX_SECRET`): 4M+ podcasts
1. Go to https://api.podcastindex.org/signup and sign up with your email.
2. They email you an **API Key** and an **API Secret**. Copy them into `PODCASTINDEX_KEY=` and `PODCASTINDEX_SECRET=`.

### AI playlists (optional, free)
The app first tries your phone's built-in AI (Gemini Nano). It only exists on some recent phones
(for example recent Pixel and Galaxy flagships). If yours has it, Settings → AI shows "Download built-in AI".
For every other phone, each user can add their own free Gemini key in the app:

1. Go to https://aistudio.google.com and sign in with a Google account.
2. Click **Get API key** → **Create API key**. No card is needed; don't turn on billing.
3. In the app: **Settings → AI → Gemini API key**, paste it, tap **Save key**.

The key stays on that phone. The free tier has a daily request limit, and in some countries
Google doesn't offer the free tier at all (the app says so if that happens).

### Apple iTunes Search, Internet Archive, ccMixter, Radio Browser
No signup and no key needed.

> Note: anything built into an APK can be extracted by a determined person. That's unavoidable for an app
> without its own server. These are free, low-risk keys. If one is ever abused, delete it on that website,
> make a new one and publish an update.

## 4. Firebase, free Spark plan (sign-in, sync, announcements). Optional.

### 4a. Create the project
1. Go to https://console.firebase.google.com and sign in with a Google account.
2. Click **Create a project**. Name: `FreeMusicPlayer`. You can switch Google Analytics off.
3. New projects start on the **Spark (no-cost)** plan. **Never click "Upgrade" or "Blaze".** Nothing in this
   app needs it. Phone sign-in, Cloud Functions and Cloud Storage are deliberately not used, because those need Blaze.

### 4b. Add the Android app
1. On the project page click the **Android** icon ("Add app").
2. **Package name:** `com.freemusicplayer.app`
3. **App nickname:** FreeMusicPlayer
4. **SHA-1:** you'll add this after step 5. You can skip it for now.
5. Click **Register app**, then **Download google-services.json**. Put the file in the `app/` folder
   (next to `app/build.gradle.kts`). Skip the rest of the wizard; the project is already set up for it.

### 4c. Turn on sign-in methods
1. **Build → Authentication → Get started → Sign-in method**.
2. **Email/Password → Enable → Save.** Password reset emails work automatically.
3. **Google → Enable**, choose your support email, **Save**.
4. Don't enable **Phone**. It needs the paid plan.

### 4d. Add your SHA-1 fingerprints (Google sign-in won't work without them)
Google sign-in checks which key signed the app, so add the SHA-1 of **every** key you use:

* **Release key** (from step 5):

```bash
keytool -list -v -keystore /path/to/freemusicplayer-release.jks -alias fmp
```

* **Debug key** (only if you run debug builds from Android Studio). In the Android Studio terminal:

```bash
./gradlew signingReport
```

Copy each `SHA1: AA:BB:...` line. In Firebase go to **Project settings (⚙️) → Your apps → FreeMusicPlayer → Add fingerprint**,
paste it and save. **Then download `google-services.json` again** and replace the old one in `app/`. It now
contains the Google sign-in client ID.

### 4e. Create the Firestore database
1. **Build → Firestore Database → Create database**.
2. Edition: **Standard**. Choose a location near you, then **Start in production mode**.
3. Open the **Rules** tab, replace everything with the contents of `firestore.rules` from this project, and click **Publish**.
   This makes sure each person can only read and write their own library.
4. Free quota: 1 GiB storage, 50,000 reads and 20,000 writes per day for the whole project. That's plenty for
   personal use. The app only syncs podcast positions about once a minute to stay well below it.
   If you go over, Firestore pauses until the next day. It never bills you on Spark.

### 4f. Announcements with Cloud Messaging (free)
Nothing to set up. To send an announcement to all users:
1. **Run → Messaging → New campaign → Notifications**.
2. Type a title and text, then **Next**.
3. Target: **Topic**, and type `announcements`. Every installed app subscribes to this topic unless the user
   turns off "Announcements" in Settings.
4. Schedule it for **Now**, then **Review → Publish**.

## 5. Create your release keystore (do this ONCE, keep it forever)

Android only installs an update if it's signed with **the same key** as the installed version. If you
lose the key, users must uninstall and reinstall the app, and their local library is lost.

1. Run this in a terminal. `keytool` comes with Android Studio; on Windows use its full path, usually
   `"C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"`:

```bash
keytool -genkeypair -v -keystore freemusicplayer-release.jks -alias fmp -keyalg RSA -keysize 4096 -validity 36500
```

2. Pick a strong password and answer the questions (your name is enough).
3. Move `freemusicplayer-release.jks` **outside** the project folder, e.g. `Documents/keys/`.
4. **Back it up** in two safe places, e.g. a USB stick and your personal cloud drive. Save the
   password in a password manager. Never upload the key to GitHub or share it.
5. Fill in `local.properties`:

```
RELEASE_STORE_FILE=/full/path/to/freemusicplayer-release.jks
RELEASE_STORE_PASSWORD=your-password
RELEASE_KEY_ALIAS=fmp
RELEASE_KEY_PASSWORD=your-password
```

(On Windows write the path with forward slashes: `C:/Users/you/Documents/keys/freemusicplayer-release.jks`.)

6. If you use Google sign-in, add this key's SHA-1 to Firebase now (step 4d).

## 6. Build the signed APK and install it

1. In the Android Studio terminal run:

```bash
./gradlew assembleRelease
```

   (Windows: `gradlew.bat assembleRelease`.) The first build downloads libraries and can take several minutes.
2. Your APK is `app/build/outputs/apk/release/app-release.apk`.
3. Copy it to your phone (USB, Google Drive, email to yourself…) and tap it. Android asks you to allow
   "Install unknown apps" for the app you opened it from. Allow it, then tap **Install**.
4. On first launch the app asks for notification permission. "On this phone" asks for permission to read your music files.

---

## Publishing an update

Users get updates through the app itself. You never send APK files to anyone again.

1. Make your changes.
2. In `app/build.gradle.kts` raise the version, e.g. `val appVersionName = "1.0.1"`.
   The versionCode is computed from it automatically (1.0.1 → 10001). The version **must go up** every time.
3. Build the APK:

```bash
./gradlew assembleRelease
```

4. Rename `app/build/outputs/apk/release/app-release.apk` to `FreeMusicPlayer-1.0.1.apk`.
5. Upload the code changes:

```bash
git add .
```

```bash
git commit -m "Version 1.0.1"
```

```bash
git push
```

6. Publish it in ONE of these two ways (the app checks both and installs whichever version is newer):

   **Way A (simplest): the `updates` folder.** Copy the APK over `updates/FreeMusicPlayer.apk`, and in
   `updates/latest.json` change `versionName` to the new version (e.g. `"1.0.1"`), `size` to the file size in
   bytes, and `notes` to what's new. Commit and push both files. Done.

   **Way B: a GitHub Release.** On GitHub open your repo, click **Releases → Draft a new release**.
   * **Choose a tag:** type `v1.0.1` (a lowercase `v` plus exactly the same version) and click "Create new tag".
   * **Title:** `FreeMusicPlayer 1.0.1`
   * **Description:** what's new. The app shows this text to users in the update dialog.
   * Drag `FreeMusicPlayer-1.0.1.apk` into the "Attach binaries" box and wait for the upload to finish.
   * Leave "Set as a pre-release" **unchecked** and "Set as the latest release" **checked**.
   * Click **Publish release**.
7. Done. Users see "Update available" the next time they open the app, or within a few hours through the
   background check. They tap **Install**. The first time, Android sends them to a settings switch
   ("Allow from this source"): they turn it on, press Back and tap Install again. Android always needs
   that final tap. Apps can't update themselves silently.

### Optional: let GitHub build releases for you
The repo includes `.github/workflows/release.yml`. It builds and publishes the release automatically when you push a tag.
It's free for public repos. I couldn't test it in my build environment, so watch the first run on the **Actions** tab.

1. On GitHub: **Settings → Secrets and variables → Actions → New repository secret**, and add:
   `KEYSTORE_BASE64` (your .jks file in base64, from the command below), `RELEASE_STORE_PASSWORD`,
   `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`, `JAMENDO_CLIENT_ID`, `AUDIUS_API_KEY`, `PODCASTINDEX_KEY`,
   `PODCASTINDEX_SECRET`, and (if you use Firebase) `GOOGLE_SERVICES_JSON_BASE64`.
   On macOS or Linux, this prints a file as base64:

```bash
base64 -w0 freemusicplayer-release.jks
```

   On macOS use `base64 -i freemusicplayer-release.jks` instead. On Windows PowerShell use
   `[Convert]::ToBase64String([IO.File]::ReadAllBytes("freemusicplayer-release.jks"))`.
2. For each release: bump `appVersionName`, write the notes in `RELEASE_NOTES.md`, commit and push, then tag and push the tag:

```bash
git tag v1.0.1
```

```bash
git push origin v1.0.1
```

The **Actions** tab shows the build, and the release appears a few minutes later.

---

## Importing playlists from Spotify

The app doesn't use Spotify's API (it now requires a paid Premium account for developers).
Two ways work:

**Quick: a share link.** In Spotify open a *public* playlist or album → **Share → Copy link**, then in the app
go to **Library → + → Import playlists**, paste it and tap **Read songs from this Spotify link**
(or share the link straight from Spotify to FreeMusicPlayer). This reads Spotify's public embed page,
which Spotify's terms of use don't allow; you chose to enable it. Spotify's page shows the first 100 songs; the app then asks for the rest page by page. If Spotify refuses, the app says so: use the data file below for those,
and may stop working if Spotify changes its page.

**Complete: your data file** (all playlists, Liked Songs and most-played):

1. On a computer or phone browser go to **spotify.com → Account → Privacy settings**.
2. Under **Download your data**, tick **Account data** and click **Request data**. Confirm the email.
3. A few days later Spotify emails a ZIP file. Save it to your phone (for example to Google Drive or Downloads).
4. In the app: **Library → + → Import playlists → Choose the ZIP / JSON / CSV file**.
5. Pick the playlists and tap **Import**. Each song is searched on Audius and Jamendo. Songs that only
   exist on paid services (most major-label hits) won't be found; the app tells you how many were matched.

## Android Auto

The app works with Android Auto. Because it's installed from GitHub and not the Play Store,
Android Auto hides it until you allow unknown sources once:

1. Open the **Android Auto** settings on your phone, scroll to the bottom and tap **Version** 10 times
   to turn on developer settings.
2. Open the menu (⋮) → **Developer settings** → turn on **Unknown sources**.
3. Reconnect to the car. FreeMusicPlayer appears in the media apps.

## Troubleshooting

| Problem | Fix |
|---|---|
| "Google sign-in isn't configured" / no account picker | Add the SHA-1 of the key that signed this APK (step 4d), re-download `google-services.json`, rebuild. |
| Sign-in screen says "isn't set up in this build" | `app/google-services.json` was missing when you built. Add it and rebuild. |
| A Settings → Content sources entry says "Needs a free API key" | Add that key to `local.properties` and rebuild. |
| "Update repo not configured" | Set `GITHUB_REPO=your-name/FreeMusicPlayer` in `local.properties` and rebuild. |
| Update dialog: "Release has no APK attached" | Edit the GitHub release and attach the `.apk` file. |
| Android says "App not installed" when updating | The new APK was signed with a different key. Always use the same keystore. |
| A source shows "unavailable" | That service is down or rate-limited. The other sources keep working. Try again later. |
| No new-episode notifications | Settings → Notifications → "New podcast episodes" on. Also allow notifications for the app in Android settings. Android may delay background checks to save battery. |
