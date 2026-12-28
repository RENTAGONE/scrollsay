# ScrollSay

**Hands-free voice control for Instagram Reels, YouTube and TikTok on Android.**

ScrollSay listens only while one of those apps is in front of you. Say short words to move through reels, open comments, like, or share a reel with a numbered list of people and a spoken note.

[Download the latest APK](https://github.com/RENTAGONE/scrollsay/releases/latest) · [All releases](https://github.com/RENTAGONE/scrollsay/releases)

> **Status:** first sideload build, v1.0.0. It is debug-signed, installs on Android 8.0 (API 26) and newer, and is not on Google Play. Screen reading is best-effort: apps change their buttons and share sheets, so check the [known limits](#known-limits) before you rely on it.

---

## Install

1. On your Android phone, open the [latest release](https://github.com/RENTAGONE/scrollsay/releases/latest) and download `ScrollSay-v1.0.0.apk`.
2. Open the downloaded file. If Android asks, allow your browser or Files app to install unknown apps.
3. Install and open **ScrollSay**.
4. Finish the four cards on the home screen:
   - **Microphone** — needed to hear commands.
   - **Accessibility** — open Android Settings, then turn on **ScrollSay voice control**. Android shows a warning for every accessibility service; ScrollSay uses it to read buttons and tap them for you.
   - **Display over other apps** — draws the small listening pill and the numbered circles on a share sheet.
   - **Notifications** — shows Pause, Resume and Stop in the notification shade. Tap the notification to reopen ScrollSay.
5. Tap the round mic button. The pill at the top says **READY** or **ON AIR** and the notification explains what ScrollSay is doing.

If you want to stop, use **Stop** in the notification, or return to ScrollSay and tap the round stop button. **Pause** keeps the service running but turns the microphone off.

---

## Voice commands

Commands are in English (US). Short words work best. You can say "S" or "Scroll".

| Say this | What happens |
| --- | --- |
| **S** / **ess** / **Scroll** / **Next** | Swipe up to the next reel. If a comment panel or keyboard is open, ScrollSay closes it first, then moves on. |
| **See comments** / **Comments** / **Open comments** | Tap the comments button. |
| **Like** / **Like it** / **Like this reel** / **Double tap** | Tap the Like button. If it already says Unlike or Liked, ScrollSay says "Already liked" and leaves it alone. Instagram and TikTok fall back to a double tap in the middle of the reel when no Like button is found. |
| **Share** / **Share it** / **Share this reel** | Open the share sheet and start the numbered share flow. |
| **3** / **third** / **number three** / **pick the third person** | While badges are on screen: choose that person or app. |
| Speak your note | While the message card is counting down: ScrollSay types your words into the message box as you speak. |
| **Send** / **Send it** / **Send now**, or finish a phrase with **send** | Send the reel and your note. For example: "love this, send". |
| **Cancel** / **Never mind** | End the voice share flow. In the number-picking step it also closes the share sheet. In the message step it leaves the app open so you can finish by hand. |

A few notes:

- Recognition checks several alternative results from Android's speech service, so "S" can still match when the first guess is "yes".
- ScrollSay pauses its own microphone while it speaks a prompt, so it does not hear itself.
- Voice commands only run in a supported app. In Chrome, WhatsApp, the home screen, or inside ScrollSay itself, listening goes to standby. The share step is the one exception: it stays on while you pick a person and type a note.

---

## How numbered sharing works

1. Say **Share**. ScrollSay taps the app's share button.
2. It finds tappable people and app rows in the share sheet and puts a numbered circle on each one. Up to nine are numbered, in reading order: top to bottom, then left to right.
3. Say a number or ordinal, such as **3** or **third**. ScrollSay taps the middle of that row.
4. If the next screen has a message box, ScrollSay enters message mode:
   - A card shows **Say your message** and a countdown. The default window is **20 seconds**; you can choose 15, 20 or 30 seconds in **Tune it**.
   - Your words appear in the box as you speak.
   - Say **Send** at any time to send, or end your sentence with "send".
   - When the note window ends, you get **12 more seconds** to say **Send**. If you keep talking instead, you get a fresh note window.
   - If time runs out completely, ScrollSay stops listening and leaves the screen open for you to finish by hand.
5. If the target opens another picker list, ScrollSay numbers that list too. If no message box appears, it hands off to the app and falls back to standby.

**What "number three" means depends on what is on screen.** ScrollSay numbers only the rows it can read and that pass its filters. System actions like Copy link, Nearby Share and Print are skipped. A row showing an avatar, a name, or "Name · App" counts as one choice. Check the badge before you speak if the sheet looks unusual.

---

## Auto-skip ads

When **Auto-skip ads** is on (the default), ScrollSay checks for on-screen labels such as **Sponsored**, **Ad**, **Promoted**, **Advertisement** or **Paid partnership** in the top part of a short-video feed. It then:

1. Taps a ready **Skip Ad** button if one is visible (YouTube long videos and some Shorts).
2. Taps **Not interested** or **Hide ad** if that action is already visible.
3. Otherwise swipes to the next item on Instagram, TikTok and YouTube Shorts.

It waits while a text box is open, so it does not swipe through comments or a message composer. A guard stops it from looping on the same ad: there is a gap between swipes, a cooldown for the same screen, a limit of two tries on the same ad, and a cap of seven skip actions per minute.

**This is not a promise to catch every ad.** ScrollSay does not use a private API or an ad list. It reads labels that the app chooses to expose. If an app renames "Sponsored", hides the label, or shows an ad without an accessible marker, it can get through. It also cannot skip an unskippable long YouTube ad; it waits for the Skip button to appear.

---

## Supported apps

| App | Packages | Notes |
| --- | --- | --- |
| Instagram | `com.instagram.android` | Reels and feed-style layouts. Instagram's own "send to" sheet must show a strong label such as "Send to", "Copy link" or "Create group" before ScrollSay numbers it. |
| YouTube | `com.google.android.youtube` | Shorts and the regular watch page. Long videos click Skip Ad; Shorts can also swipe on. |
| TikTok | `com.zhiliaoapp.musically`, `com.ss.android.ugc.trill` | Global and regional TikTok packages. |

Facebook Reels, Snapchat Spotlight and other apps are **not** in this build. The rules live in one file, [`AppProfiles.kt`](app/src/main/java/com/scrollsay/app/accessibility/AppProfiles.kt), so adding a profile is straightforward once someone can test its labels on a real phone.

---

## Permissions and privacy

| Permission | Why ScrollSay needs it |
| --- | --- |
| Microphone (`RECORD_AUDIO`) | Hears commands and your spoken note. |
| Accessibility service | Reads visible buttons and labels, taps controls and performs swipes, types into the message box, and reads the share sheet. Android grants this access only after you turn it on in Settings. |
| Display over other apps (`SYSTEM_ALERT_WINDOW`) | Draws the listening pill and the numbered share overlay. |
| Notifications and foreground service | Keeps voice control running with a visible Pause / Stop notification, and keeps the microphone available while another app is in front. |
| Internet | **Not requested by ScrollSay.** Your phone's speech recognition service may use the network depending on its own settings. |

What stays on the phone:

- ScrollSay has no account, no analytics and no server of its own. Its list of recent actions and your settings are stored in the app's private storage on the phone.
- Command speech is handed to the Android speech recognizer chosen by your phone. That recognizer may send audio to its provider (often Google) or work offline, depending on your phone and its speech settings.
- Spoken notes are put into the other app's message box as text. **Check the box before you send**; ScrollSay does not send until it hears "Send" and finds a Send button.
- ScrollSay reads only the screen in front of it, and acts only after it hears one of its commands (or when auto-skip sees an ad label in a supported app). It does not read or store passwords or your message history.

Turn the accessibility service off in Android Settings, or press **Stop** in the notification, to end access at any time.

---

## Known limits

- **Apps change.** Accessibility labels and share sheets are not a public API. Instagram, YouTube and TikTok update often. A button rename can break "Like" or "Share" until the rules in `AppProfiles.kt` are updated.
- **Share targets differ.** Some share targets send immediately with no message box; some open a contact picker; some apps use a custom composer that ignores Android's set-text action. ScrollSay tells you what it did and leaves the screen open when it cannot finish. It never keeps tapping blindly after a limit.
- **Some apps are not covered.** Only Instagram, YouTube and TikTok are supported.
- **Speech is not perfect.** Single letters and short words can be misheard, and background noise makes that worse. Commands are English (US) only. The phone needs a speech recognition service installed; if it has none, ScrollSay shows "Speech unavailable".
- **Battery and background limits.** Continuous listening uses the microphone. ScrollSay stops the microphone when the screen is off, when voice control is paused, and outside supported apps. Some phone makers still kill background services; if that happens, reopen ScrollSay or use the notification action to start again.
- **Auto-skip is best-effort.** See [Auto-skip ads](#auto-skip-ads).
- **UI has not been run on a physical phone in this build.** The unit tests and APK build are checked in CI. On-device behavior of accessibility, microphones and share sheets can only be confirmed on a real Android device.
- **Sideload build.** The APK is debug-signed and intended for direct installation while the app is being tested. It is not a Play Store release.
- **No affiliation.** ScrollSay is not made by or connected to Instagram, YouTube or TikTok.

---

## Build from source

Requirements: JDK 17 and Android SDK platform 35 with build-tools 35.0.0. The Gradle wrapper downloads Gradle 8.9.

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

The app is written in Kotlin with Jetpack Compose. Main parts:

| Path | Job |
| --- | --- |
| `app/src/main/java/com/scrollsay/app/ui/` | Home screen, setup checklist, command cheat sheet, settings and recent actions. |
| `voice/CommandParser.kt` | Pure command, target-number and note-dictation rules (JVM tested). |
| `voice/VoiceCommandService.kt` | Foreground microphone service, continuous speech recognition, notification, listening pill. |
| `accessibility/ScrollSayAccessibilityService.kt` | Foreground app detection, taps and swipes, direct commands, auto-skip. |
| `accessibility/ShareFlow.kt` | Share-sheet scan, numbered picking, message typing, send and timers. |
| `accessibility/AppProfiles.kt` | Per-app button and ad labels. |
| `overlay/OverlayController.kt` | Custom-drawn listening pill and share overlay. |

CI: [`.github/workflows/android.yml`](.github/workflows/android.yml) runs unit tests and `assembleDebug` on every push. Pushing a `v*` tag also publishes a GitHub Release with the APK attached.

### Test coverage

The JVM tests cover:

- command phrases, including "S", "see comments", "like", "share" and "cancel";
- target parsing from digits, words and ordinals;
- note dictation with partial results, finalized segments, "send" and trailing "send";
- the ad-skip guard (minimum gap, same-ad cooldown, retry limit, per-minute cap);
- app package detection and label-rule boundaries.

Accessibility traversal, the share flow and the UI are not covered by automated tests in this release because they need a real Android device and another app's screen.

---

## Credits

Bundled fonts are used under the SIL Open Font License: **Bowlby One** and **Manrope**. License texts are in [`licenses/`](licenses/).
