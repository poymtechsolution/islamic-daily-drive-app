# Islamic Daily Drive — Android App

Developer: Abubakar Muhammad Basheer
Package: com.islamicdailydrive.app · Version 2.0 (code 11) · Android 7.0+ (min SDK 24, target SDK 33)

v2.0: minimal background-audio service. v1.9 still crashed
("keeps stopping") on Recents/minimize while Al-Fatihah played
(screen recording 27 Dec). AudioService rewritten minimal:
no MediaSession/MediaStyle, no audio-focus listener, no wifi/
wake locks beyond MediaPlayer wake mode, no persisted-state
saver, no sticky restart, no stream retry. startForeground()
is now called FIRST for every action including notification
Pause/Stop (getForegroundService requires it). targetSdk
34 -> 33. Crash log + breadcrumbs written to
Android/data/com.islamicdailydrive.app/files/crash-log.txt —
if it still stops, send that file. WebView renderer-gone now
destroys the dead WebView and recreates instead of reusing it.
Test: install v2.0 over v1.9, play Al-Fatihah, press Recents/
Home, lock screen — audio should continue, notification shows
Pause/Stop. Repeat morning + evening adhkar and ruqyah.

## What's new in 1.5 — website BUNDLED in the app (offline fix)
The full website is now built into the app itself (assets/index.html).
The app opens instantly with NO data and NO Muse header / sign-up button
— that wrapper is gone completely. Front page, Hijri calendar, hadith,
duas, adhkar text, dhikr, 99 Names, teachings, marriage/family and kids
work offline immediately on first open.

Tap ⬇ Offline and download the LIGHT pack (~100 MB) once for offline
Qur'an reading (Arabic/English/Yoruba/Hausa), recitation audio for
47 surahs, morning/evening adhkar audio and prayer times. FULL pack
(1.9 GB) remains optional. Surah audio requests from the site are now
matched correctly (chapter_recitations + per-ayah audio), so downloaded
audio plays offline.

v1.9: minimize-crash fix. v1.8 closed after minimize on the Itel.
Removed ALL startup dialogs (background-audio/battery prompt at
2.5s and offline prompt at 4s — showing a dialog or launching
battery settings from a paused/minimized activity could crash or
look like closing), removed the battery-optimisation permission,
guarded dialogs to only show while the app is in front, wrapped
the audio service so a service error can never kill the app,
removed risky startForeground-on-task-removed and wifi lock,
added WebView renderer-gone recovery and wider configChanges so
the activity is not recreated. Background audio (below) unchanged.
Test: install v1.9 over v1.8, open, minimize immediately, reopen —
app should still be there; then play surah/adhkar, minimize +
lock screen, audio continues with notification controls.
If notifications are off, turn them on in phone Settings > Apps >
Islamic Daily Drive > Notifications (no in-app prompt anymore).

v1.8: background-audio hardening after v1.7 still stopped on
minimize on Itel/HiOS. ALL audio (Qur'an surah/ayah, morning and
evening adhkar, ruqyah, dua) routes through the native foreground
media service: foreground starts first, the service stays alive
between adhkar/ruqyah tracks (next-track starts are legal while
minimized), wake/wifi locks, stopWithTask=false, persisted
track/position resumes after an OEM kill, stream retry with
browser headers, offline-file fallback to streaming, and a
one-time prompt to allow notifications + unrestricted battery.
Test on the phone: play a surah, morning adhkar Play All, evening
adhkar and ruqyah; minimize + lock screen each time — audio
should continue with Pause/Stop in the notification, and adhkar
should move to the next dhikr by itself.

Note: because the website is bundled, website updates reach the app when
a new app version is released. Qur'an/prayer/audio data still refreshes
live when data is on.

## What's new in 1.4 — LIGHT offline pack (~100 MB)
The offline dialog now offers two choices:

**LIGHT pack — about 100 MB (recommended)**
- Full Qur'an text: Arabic + English + Yoruba + Hausa, all 114 surahs (~7 MB)
- Recitation audio at 64 kbps for Juz Amma (surahs 78–114) plus
  Al-Fatihah, Al-Kahf, Ya-Sin, As-Sajdah, Ar-Rahman, Al-Waqi'ah,
  Ad-Dukhan, Al-Jumu'ah, Al-Mulk and Al-Muzzammil (~78 MB)
- Morning/evening adhkar audio (~13 MB)
- Prayer times (Ilorin, 2 years), hadith, duas, calendar, all sections
- Any other surah's audio downloads by itself the first time you play it
  with data on, then stays saved for offline listening.

**FULL pack — about 1.9 GB**
Everything, including recitation audio for all 114 surahs and all adhkar
audio. Full Qur'an recitation is about 31 hours of audio, so even at low
quality it cannot fit in 100 MB — that is why the light pack contains the
most-listened surahs. Use Wi-Fi for the full pack.

Both packs: progress in app + notification, pause/resume (finished files
kept), storage shown in the dialog. Long-press the ⬇ Offline button to
delete the pack and free space.

## What's new in 1.3 — FULL offline download
Tap the green **⬇ Offline** button in the app (it also asks on first open).
One download, then **everything works without data**:
- Full Qur'an text: Arabic + English + Yoruba + Hausa, all 114 surahs
- Qur'an recitation audio: all 114 surahs (Mishary Alafasy)
- Adhkar & ruqyah audio (Hisnul Muslim)
- Prayer times for Ilorin (current + next year)
- Hadith, duas, Hijri calendar, dhikr, 99 Names, teachings, kids — all sections

**Size: about 1.9 GB** (mostly Qur'an audio, measured 1.79 GB for the
114 surah files). Use Wi-Fi if possible, keep the phone charging, and make
sure you have at least 2.5 GB free. Progress shows in the app and in a
notification; you can pause and resume — finished files are kept, nothing
restarts from zero. The same dialog shows storage used and can delete the
offline pack to free space.

Honest limits: prayer times in the pack are for Ilorin; a different city
still needs data once. If the website ever changes its audio/API addresses,
the pack mapping may need an app update. First download needs internet —
after that, no data needed.

## What's new in 1.2
- **Cleaner app screen:** the Muse host header at the top of the public
  web page (including its "Sign up" button) is now hidden inside the app,
  so only Islamic Daily Drive itself shows. The website itself never had a
  sign-up button — that came from the page wrapper.

## What's new in 1.1
- **Offline use:** open the app once with data on, and it downloads/saves the
  website content to the phone. After that, the app opens and works without
  data. A banner at the bottom shows when you are offline using the saved
  version. Turn data on again anytime to refresh to the latest content.
- **Daily notifications:** rotating Islamic reminders, scheduled on the phone
  itself (see below).

## Notifications
These are on-device scheduled notifications — they work offline, need no
server, and tapping one opens the app:
- **6:30 AM daily** — Verse of the Day (rotating Qur'an verses with citations)
- **1:00 PM daily** — Hadith reminder (rotating authentic hadith with citations)
- **7:00 PM daily** — Evening adhkar reminder
- **11:00 AM every Friday** — Jumu'ah reminder

Allow notifications when the app asks. Reminders survive phone restart.

Honest note: this is not yet "remote push" (messages Basheer sends anytime
from outside, e.g. "new video today"). That needs Firebase Cloud Messaging
plus a Google/Firebase account setup later. The scheduled reminders above
need no account and no data.

## Offline: what works without data
After the first online open (browse the sections you use so they download):
- ✅ App opens, front page, Hijri calendar, daily verse/hadith/dua
- ✅ Hadith collection, duas, adhkar text, dhikr counter, 99 Names,
  teachings, marriage & family, children's corner (built-in content)
- ✅ Qur'an/prayer data already downloaded for pages you opened
- ❌ New prayer-time lookups for a new city, Qur'an pages never opened,
  and audio recitation/adhkar audio not yet downloaded still need data
  the first time. Once downloaded, saved copies are reused offline.

Tip: on Wi-Fi/data, open Qur'an, Prayer Times, Adhkar and Ruqyah once so
everything important is saved on the phone.

## Test on your phone (APK)
1. Download `IslamicDailyDrive.apk` to your Android phone.
2. Tap the file. Android will ask to allow installing from your browser/Files app — allow it for this install.
3. Tap Install, then Open. Allow notifications when asked.
4. Open it once with data on so content downloads for offline use.
   Facebook/YouTube/TikTok links open in those apps/browser.

## Play Store next steps
- `IslamicDailyDrive.aab` is the file Play Console accepts for upload.
- Create a Google Play Console developer account: one-time US$25 fee, identity verification required.
- New personal accounts must run a closed test (at least 12 testers opted in for 14 continuous days) before applying for production access — confirm current rules in Play Console.
- You will need: a privacy policy URL, app icon (play-store-icon-512.png included), feature graphic (1024×500), phone screenshots, short/full descriptions, content rating questionnaire, data safety form, and target audience declaration.
- Google may review WebView-wrapper apps closely: the app offers clear value (offline use + daily notifications). Be ready to explain it is your own website/content.
- Exact-alarm permission: Play policy restricts SCHEDULE_EXACT_ALARM; if Play objects, we can switch reminders to inexact timing.

## ⚠️ Keystore — keep safe forever
The signing keystore is at `~/workspace/islamic-daily-drive-android/release.keystore`, with passwords in `keystore-credentials-PRIVATE.txt` in the same folder. Back both up somewhere safe and private. If lost, you cannot update the app on Play Store under the same listing. Never share them publicly.

## v2.1 diagnostic (27 Dec 2026) — crash on minimize
Removed web.saveState/restoreState (ran on every minimize), WebView
software layer (Recents snapshot GPU crash on Itel), deferred renderer
recreate to onResume, POST_NOTIFICATIONS asked on first Play not startup,
DownloadService startForeground on every start, AudioService foreground
before log IO. New 📋 Log button: tap = view/share crash log (WhatsApp);
long-press = safe mode toggle (disables native service, plain WebView
audio) to isolate the crash. Test: install over v2.0, play Al-Fatihah,
Recents/Home, lock screen; then morning/evening adhkar + ruqyah.
If it still stops: reopen app, tap 📋 Log > Share log > WhatsApp to Muse.
