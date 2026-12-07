# Diary of AD

Fast, local-first note-taking for Android (Kotlin, Jetpack Compose, Room). Cloud sync goes through the
user's own Google Drive hidden app-data folder with Google sign-in, with no Firebase project.

## Features
- Home: a **Today** grid of small cards (most recent first) above a paged **Earlier** list. Long-press a card for **Set reminder** (date and time) or **Delete** (with undo).
- **+** opens a ruled-paper editor: text sits on lines, pictures can be added, dragged, pinched, rotated and layered anywhere on the page.
- Reminders use exact alarms and survive reboot. They sync, so other phones notify too.
- **App lock** (Settings): password on open and after 30 s away. The lock settings sit behind a one-time **master password**, which is also the only way to reset the app password. Passwords are stored as salted PBKDF2 hashes; 5 wrong tries trigger a timeout.
- Omnitrix-inspired theme (original vector art, not official artwork): dial FAB with a transformation burst, staggered card entrances, hourglass sync indicator, intro and lock-screen animations. Honors the system "remove animations" setting.
- Settings exposes the Astra Sync tuning (upload chunk, buffer, preview size, preview cache, Wi-Fi-only large transfers, keep originals).

## Speed design (from `astra cloud sync.md`)
- A save is one SQLite transaction (note + outbox row). Sync runs afterwards in WorkManager.
- Home lists read a compact projection (title, preview) and are paged; images never load on the home screen.
- Metadata travels as small immutable batches `b_<device>_<seq>.json`; previews (256 px) go first, originals are resumable (1 MiB chunks), verified by MD5, and downloaded on demand.
- Per-field last-writer-wins stamps (text, reminder, delete, picture layout) so devices converge; replay is idempotent.
- Account switches reset account-bound sync state. Unsynced originals and pinned media are never evicted.

## Google sign-in setup (no Firebase)
1. Run `./keystore.sh` to print the package name (`com.diaryofad.app`) and SHA-1.
2. Google Cloud Console: create a project, enable **Google Drive API**, configure the OAuth consent screen (add yourself as a test user), then create an **OAuth client ID of type Android** with that package name and SHA-1.
3. Install the APK and tap **Settings > Continue with Google**. The same values are shown in-app under "Show app identity".

## Build
```
./keystore.sh build      # signed release APK -> dist/Diary-of-AD.apk
./gradlew testDebugUnitTest
```
`keystore.sh` creates `keystore/diary-of-ad.jks` and `keystore.properties` on first run; both are git-ignored.
To reuse an existing key, drop those two files in, or set `DIARY_KEYSTORE_FILE`, `DIARY_KEYSTORE_PASSWORD`, `DIARY_KEY_ALIAS`, `DIARY_KEY_PASSWORD`.
`./keystore.sh secrets` prints values for CI secrets (see `.github/workflows/build.yml`).

## Known limits
- Search uses SQL LIKE on note text; add FTS if libraries grow very large.
- Fresh-device restore replays all batches; add periodic snapshot compaction for very long histories.
- Sign-out is local; revoke Drive access at myaccount.google.com > Security.
