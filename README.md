# ScrollSay

**Hands-free voice control for Instagram Reels, YouTube Shorts and TikTok on Android.**

Say short words to move through reels, open comments, like, save, repost, comment, reply or share. ScrollSay listens only while one of those apps is in front of you. The speech engine runs on the phone and reads the mic directly without audio focus, so it is built to keep reel sound playing.

[Download the latest APK](https://github.com/RENTAGONE/scrollsay/releases/latest) · [All releases](https://github.com/RENTAGONE/scrollsay/releases)

> **Status:** v2.1.0 sideload build for Android 8.0 (API 26) and newer. It is signed with a permanent release key, so later APKs install as updates. It is not on Google Play. Screen reading is best-effort: apps change their labels and share sheets.

---

## Install or update

1. On your Android phone, open the [latest release](https://github.com/RENTAGONE/scrollsay/releases/latest) and download `ScrollSay-v2.1.0.apk`.
2. Open the downloaded file. If Android asks, allow your browser or Files app to install unknown apps.
3. Install and open **ScrollSay**.
4. Finish the four setup cards on the home screen:
   - **Microphone** — needed to hear commands.
   - **Accessibility** — open Android Settings, then turn on **ScrollSay voice control**.
   - **Display over other apps** — draws the top listening pill and numbered share circles.
   - **Notifications** — shows Pause, Resume and Stop in the notification shade.
5. Tap the round mic button. Open Instagram, YouTube or TikTok. Say **S**, **scroll** or **scrolls** to go to the next reel.

**Coming from v1.0.0:** uninstall the old test build one time. It used a different test key, so Android will not install v2 over it. After v2, every release uses the same key and the same app ID. New APKs install over the old one and keep your settings and custom commands.

**Updating later:** download the new APK from a newer release and open it. Android installs it as an update. Do not uninstall first.

---

## What is new in v2.1

- **Toggle fix for Like, Save and Repost.** ScrollSay now reads the selected/checked state of a button, and it remembers a toggle for the same screen for a few seconds. Say **like** on a liked reel and it does nothing. Say **unlike**, **unsave** or **unrepost** and it removes your action instead of ignoring it.
- **Faster commands.** The command grammar is smaller, partial-command waits are shorter, swipes are tighter, and ad checks run sooner. Short words like **like** and **off** fire sooner than scroll commands, which wait a little for a number.
- **Direction fix.** **up** / **scroll up** now goes to the previous reel. **down** / **scroll down** goes to the next reel. Both take a number, such as **up 2**, **scroll up 3**, **down 2** or **scroll down 2**.
- **Navigation.** Say **reels** (or **shorts** on YouTube), **chat** (or **messages**, **inbox**), **home** and **search** to open those tabs.
- **Reply to a comment by number.** Say **reply 2**, **reply to two** or **reply to the second comment** to tap that visible Reply button.
- **Pause, volume and brightness.** Say **pause** / **play** to toggle playback, **volume up** / **volume down** (or **louder** / **quieter**), and **brightness up** / **brightness down**.
- **2x speed.** Say **speed** or **two x** to hold a finger on the video for apps with hold-for-2x playback. Say **normal speed** to release it. It also releases after 45 seconds, on scroll, or when the app changes.
- **Off and start.** Say **off** to stop listening for commands. Only **start**, **wake up** or **restart** will wake it again. **restart** also rebuilds the speech engine.
- **Emoji words.** Spoken names become emoji in notes, comments and replies, such as **cry** → 😭, **sad** → 😢, **question mark** → ❓, **heart** → ❤️ and **fire** → 🔥.
- **Comment and reply sending.** More send labels, trailing "post" / "reply" in one phrase (for example "nice video post"), a direct tap on the Send/Post button, and a keyboard send fallback.
- **Cancel while typing.** Say **cancel**, **stop**, **never mind** or "… cancel" at the end of a sentence. Cancel is checked sooner.
- **Ad skip is faster.** Auto-skip checks run after 120 ms instead of 360 ms, and it waits less after a swipe or hide.

The on-phone Vosk speech engine, comment/reply flow, share flow, custom commands, ad blocking and pulsing top pill from v2 are still here.

> **The green microphone dot still appears** while any app records audio; Android requires it. What is gone is the system speech screen and the audio-focus pause.

> **Changed in v2.1:** earlier builds used **scroll down** for the previous reel and **scroll up** for the next reel. v2.1 makes **up = previous** and **down = next** so they match **up** and **down** with numbers.

---

## Voice commands

Commands are in English (US). Short words work best. You can say **S**, **ess**, **scroll** or **scrolls**.

| Say this | What happens |
| --- | --- |
| **S** / **ess** / **scroll** / **scrolls** / **next** / **down** / **scroll down** | Go to the next reel. If a comment sheet or keyboard is open, ScrollSay closes it first, then moves on. |
| **Previous** / **prev** / **up** / **scroll up** / **go back a reel** | Go to the previous reel. |
| **Next 3** / **down 3** / **scroll 3 times** / **S x3** / **previous 2 times** / **up 2** / **scroll up 3** | Move several reels. Counts from 1 to 10 work. |
| **Reels** / **open reels** / **shorts** | Open the Reels tab (Instagram), Shorts (YouTube) or Home feed (TikTok). |
| **Chat** / **chats** / **messages** / **inbox** | Open your chats (Instagram and TikTok). |
| **Home** / **go home** | Open the home feed. |
| **Search** / **open search** | Tap the Search or Explore tab. |
| **Comments** / **see comments** / **open comments** | Open the comments. If comments are already open, this starts a comment instead. |
| **Comment** / **write comment** / **add comment** | Open the comments and focus the comment box. Speak your comment, then say **post**, **send** or **reply**. |
| **Scroll comments** / **comments up** / **next comments** | Swipe up inside the comments. Add a number to move more pages, such as **comments up 3**. |
| **Comments down** / **scroll comments down** | Swipe down inside the comments. |
| **Reply** / **reply to comment** / **reply to this** | Tap the first visible Reply button, open the reply box, type your spoken reply, then send with **reply** or **send**. |
| **Reply 2** / **reply to two** / **reply to the second comment** | Tap the second visible Reply button instead of the first. Numbers 1 to 9 work. |
| **Open replies** / **view replies** / **see replies** | Open a visible reply thread. |
| **Like** / **like this reel** / **double tap** | Like the current reel. If it is already liked, ScrollSay says so in the pill. |
| **Unlike** / **remove like** / **undo like** | Remove your like. |
| **Save** / **bookmark** / **save this reel** | Save it. |
| **Unsave** / **remove from saved** / **unbookmark** | Remove it from saved. "On save" also works when the speech model hears that. |
| **Repost** / **repost this** | Repost it (Instagram and TikTok). If it is already reposted, nothing changes. |
| **Undo repost** / **unrepost** / **remove repost** | Remove your repost. "On repost" also works when the speech model hears that. |
| **Share** / **share this reel** / **send to** | Open the share sheet and start the numbered share flow. |
| **3** / **third** / **number three** / **pick the third person** | While badges are on screen: choose that person or app. |
| Speak your note | While the message card counts down: ScrollSay types your words into the box as you speak. |
| **Send** / **send it** / **send now** | Send the share, comment or reply. For a note, "love this, send" sends with the words before "send". For comments, **post** also sends. For replies, **reply** also sends. |
| **Cancel** / **stop** / **never mind** / "… cancel" | End the current flow. A share sheet closes in the picking step. Open chats and composers stay open so you can finish by hand. |
| **Pause** / **play** | Toggle video playback with the media play/pause key. |
| **Volume up** / **louder** / **volume down** / **quieter** | Change media volume. |
| **Brightness up** / **brighter** / **brightness down** / **dimmer** | Change screen brightness in steps. Allow **Modify system settings** in **Tune it** first. |
| **Speed** / **two x** / **faster** | Hold a finger on the video for 2x playback in apps that support hold-for-2x (TikTok, YouTube Shorts). |
| **Normal speed** / **no 2x** / **one x** | Release the 2x hold. |
| **Off** / **sleep** / **stop listening** | Stop listening for commands. The pill shows **OFF**. The mic stays on only for wake words. |
| **Start** / **wake up** | Wake from **off** and listen for commands again. |
| **Restart** | Wake, reset the speech recognizer and listen again. |
| Emoji words | In a note, comment or reply, say **cry** (😭), **sad** (😢), **question mark** (❓), **exclamation mark** (❗), **heart** (❤️), **fire** (🔥), **lol** (😂), **thumbs up** (👍), **clap** (👏), **pray** (🙏), **wink** (😉), **smile** (😊), **cool** (😎), **angry** (😡), **thinking** (🤔), **party** (🎉), **100** (💯) and more. |

A few notes:

- Recognition checks both partial and final results. A command can fire before Android's normal end-of-sentence pause.
- Short pauses are handled: scroll commands wait a little longer so a number can arrive, such as "up 3". Other commands fire sooner.
- **Up** and **scroll up** go back; **down** and **scroll down** go forward. This changed in v2.1.
- Saying **off** does not turn the microphone off completely: the mic stays open for the wake words **start**, **wake up** and **restart**, so you can wake it by voice. Press **Stop** in the notification to turn the mic off fully.
- ScrollSay pauses its own microphone only while its spoken prompts play (when **Spoken prompts** is on).
- Voice commands run only in a supported app. In Chrome, WhatsApp, the home screen or ScrollSay itself, listening goes to standby. A share, comment or reply flow is the exception: it stays on while you pick a person and speak your note.
- If the bundled engine cannot start, ScrollSay falls back to Android's speech recognizer. The home screen shows **Speech: System** in that case.

---

## Custom commands

Open **My commands** on the home screen.

1. Type the phrase you want to say.
2. Pick an action from the row of chips.
3. Choose **Repeat** for Next, Previous, Comments up or Comments down.
4. For **Tap a button by name**, type the button's label, such as `Inbox`, `Activity`, `Messages` or `Search`.
5. Tap **Add command**.

Examples:

- Phrase `jump` with **Next reel x3** → say "jump" to move three reels.
- Phrase `double tap it` with **Like** → say "double tap it" to like.
- Phrase `open inbox` with **Tap a button by name** → target `Inbox` → say "open inbox" to tap Inbox.
- Phrase `save this one` with **Save**.

Custom phrases are stored on the phone. Saying the same phrase again replaces the old command. Remove a command with **Remove**. Custom commands work in the supported apps and obey the same screen guards as built-in commands.

---

## How sharing works

1. Say **Share**. ScrollSay taps the app's share button.
2. It finds tappable people and app rows in the share sheet and puts a numbered circle on each one. Up to nine are numbered, in reading order: top to bottom, then left to right.
3. Say a number or ordinal, such as **3** or **third**. ScrollSay taps the middle of that row.
4. If the next screen has a message box, ScrollSay enters message mode:
   - A card shows **Say your message** and a countdown. The default window is **20 seconds**; choose 15, 20 or 30 seconds in **Tune it**.
   - Your words appear in the box as you speak.
   - Say **Send** at any time to send, or end your sentence with "send".
   - When the note window ends, you get **12 more seconds** to say **Send**. If you keep talking instead, you get a fresh note window.
   - If time runs out completely, ScrollSay stops listening and leaves the screen open for you to finish by hand.
5. If the target opens another picker list, ScrollSay numbers that list too. If a Send button appears without a message box, saying **send** taps it. If nothing opens, ScrollSay stops and leaves the app alone.

**What "number three" means depends on what is on screen.** ScrollSay numbers only rows it can read and that pass its filters. System actions like Copy link, Nearby Share and Print are skipped. Check the badge before you speak if the sheet looks unusual.

**Comments and replies** use the same message card:

- **Comment** → comment box → speak → **post**, **send**, **submit** or **done**.
- **Reply** → first visible Reply button (or **reply 2** for the second one) → reply box → speak → **reply**, **send** or **post**.
- You can end the sentence with the send word, for example "nice video post". You can also say **cancel** or **stop** to stop the flow.
- Spoken emoji names become emoji in the typed text.
- If the box cannot be found within about four seconds, the flow stops with an error in the pill instead of typing into the wrong field.

---

## Auto-skip ads

When **Auto-skip ads** is on (the default), ScrollSay checks for on-screen labels such as **Sponsored**, **Ad**, **Promoted**, **Advertisement**, **Paid partnership** or **Paid promotion**. It uses accessibility only, so it keeps working when voice control is stopped, as long as accessibility access is on and a supported app is in front.

What it does depends on the screen:

1. **Skip button** — if **Skip Ad** is visible (YouTube long videos and some Shorts), it taps it.
2. **Hide action** — if **Not interested**, **Hide ad**, **Hide post**, **See fewer** or **See less** is already visible, it taps it.
3. **Short-video feed** (Reels, Shorts, TikTok) — swipes up to the next item.
4. **Home or feed ad** (not full-screen) — with **Block and report ads** on, it opens the ad's **More options** menu and chooses **Not interested** or **Hide**. If neither is offered and the same ad is still there, it chooses **Report**, and confirms a report dialog when one appears.
5. **Long YouTube ad** — waits for its Skip button instead of scrolling the page.

It waits while a text box is open, so it does not swipe through comments or a composer. A guard limits repeats: there is a gap between actions, a cooldown for the same screen, a limit of two tries on the same ad, and a cap per minute. When the same ad is reported again, the log includes a streak count such as **(4 ads in 2 min)**.

**This is not a promise to catch every ad.** ScrollSay does not use a private API or an ad list. It reads labels that the app chooses to expose. If an app renames "Sponsored", hides the label, or shows an ad without an accessible marker, it can get through. It also cannot skip an unskippable long YouTube ad; it waits for Skip to appear. Turn off **Block and report ads** if you only want swipes, or turn off **Auto-skip ads** completely in **Tune it**.

---

## Supported apps

| App | Packages | Notes |
| --- | --- | --- |
| Instagram | `com.instagram.android` | Reels, home feed ads, comments, reply threads, Save, Like/Unlike, Repost, numbered Share. |
| YouTube | `com.google.android.youtube` | Shorts and regular videos. Long videos click Skip Ad; Shorts can swipe on. Save may open a playlist sheet. |
| TikTok | `com.zhiliaoapp.musically`, `com.ss.android.ugc.trill` | Global and regional TikTok packages. |

Facebook Reels, Snapchat Spotlight and other apps are **not** in this build. The rules live in one file, [`AppProfiles.kt`](app/src/main/java/com/scrollsay/app/accessibility/AppProfiles.kt), so adding a profile is straightforward.

---

## Permissions and privacy

| Permission | Why ScrollSay needs it |
| --- | --- |
| Microphone (`RECORD_AUDIO`) | Hears commands, notes, comments and replies with the on-phone speech model. |
| Accessibility service | Reads visible buttons and labels, taps controls, performs swipes, types into message boxes, reads share sheets and detects ad labels. Android grants this only after you turn it on in Settings. |
| Display over other apps (`SYSTEM_ALERT_WINDOW`) | Draws the top listening pill and numbered share overlay. |
| Notifications and foreground service | Keeps voice control running with a visible Pause / Stop notification. |
| Modify system settings (`WRITE_SETTINGS`) | Optional. Lets **brightness up** and **brightness down** change screen brightness. Tap **Allow** in **Tune it**. |
| Internet | **Not requested by ScrollSay.** Speech recognition runs from the bundled model on the phone. |

What stays on the phone:

- ScrollSay has no account, no analytics and no server of its own. Settings, custom commands and the small recent-actions log are stored in the app's private storage.
- The bundled English model is Vosk `vosk-model-small-en-us-0.15` from Alpha Cephei, used under Apache 2.0. No speech audio is sent to a server by ScrollSay.
- If the on-phone engine cannot start, the fallback uses the Android speech recognizer chosen by your phone. That recognizer may send audio to its provider or work offline, depending on your phone settings.
- Spoken notes, comments and replies are put into the other app's text box as text. **Check the box before you send.** ScrollSay sends only after it hears Send (or Post/Reply in those flows) and finds the button.
- ScrollSay reads only the screen in front of it. It acts after a voice command, or when auto-skip sees an ad label in a supported app. It does not read or store passwords or your message history.

Turn accessibility off in Android Settings, or press **Stop** in the notification, to end access at any time.

---

## Known limits

- **Not tested on a physical phone by the build pipeline.** v2.1.0 passed JVM unit tests and the signed APK passed signature checks. The on-phone model handled the v2.0.1 command grammar in offline tests; the smaller v2.1 grammar was checked by a unit test that every phrase parses. Real speech, overlays, accessibility taps, share sheets, ad menus, volume, brightness and 2x hold still depend on your phone and the current app versions.
- **Apps change.** Accessibility labels and share sheets are not a public API. Instagram, YouTube and TikTok update often. A button rename can break Like, Share, Reply or an ad rule until `AppProfiles.kt` is updated.
- **Share targets differ.** Some share targets send at once with no message box; some open a contact picker; some use a custom composer that ignores set-text and paste. ScrollSay stops and leaves the screen open when it cannot finish.
- **Reply picks a visible Reply button.** Say **reply 2** for the second visible one. If the comment you want is not on screen, scroll it into view first. Some apps show Reply only after you tap a comment.
- **Brightness needs a special permission.** Android requires **Modify system settings** for brightness changes. Until you allow it, brightness commands show an error in the pill.
- **2x speed depends on the app.** It works by holding a finger on the video, which TikTok and YouTube Shorts use for 2x. Long-press behavior can change, and Instagram may not have hold-for-2x. Say **normal speed** to release; it also releases after 45 seconds, on scroll, or when you leave the app.
- **Unsave and unrepost need a readable state.** ScrollSay checks for Saved/Reposted labels and selected/checked state, and remembers a recent toggle on the same screen. If an app hides its state completely, the pill may say it is already saved or not saved.
- **Saying "comment" can be heard as "comments".** If that happens, it opens the comments first. Say **comment** or **comments** again to open the comment box, or use **write comment** / **add comment**.
- **Speech is not perfect.** Single letters and short words can be misheard, and background noise makes that worse. Commands are English (US) only. The model is small and fast rather than large and slow.
- **Green mic dot.** Android shows its microphone indicator while ScrollSay listens. ScrollSay stops the mic when the screen is off, when paused, and outside supported apps. Keeping the mic on during reel playback uses more battery than a wake-word chip, but is needed for instant commands.
- **Battery and background limits.** Some phone makers kill background services. If that happens, reopen ScrollSay or use the notification action to start again.
- **Auto-skip is best-effort.** See [Auto-skip ads](#auto-skip-ads). Automatic reporting acts only on labels that look like ads and menus it opened; app changes can cause misses.
- **Sideload build.** Signed with a release key for direct installation, not distributed on Google Play.
- **No affiliation.** ScrollSay is not made by or connected to Instagram, YouTube or TikTok.

---

## Build from source

Requirements: JDK 17 and Android SDK platform 35 with build-tools 35.0.0. Gradle 8.9 is downloaded by the wrapper. The Vosk model is bundled in `app/src/main/assets/model-en-us/` (about 68 MB unpacked).

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest
./gradlew assembleDebug
# Debug APK: app/build/outputs/apk/debug/app-debug.apk
```

Signed release build (needs the release key):

```bash
export ANDROID_KEYSTORE_PATH=/path/to/scrollsay-release.jks
export ANDROID_KEYSTORE_PASSWORD=...
export ANDROID_KEY_ALIAS=scrollsay
export ANDROID_KEY_PASSWORD=...
export RELEASE_TAG=2.1.0
export VERSION_CODE=20100
./gradlew assembleRelease
# Release APK: app/build/outputs/apk/release/app-release.apk
```

The APK name is `ScrollSay-v<version>.apk`. The version code is `major * 10000 + minor * 100 + patch`, so `v2.1.0` is `20100`. Every release must raise it.

Main parts:

| Path | Job |
| --- | --- |
| `app/src/main/java/com/scrollsay/app/ui/` | Home screen, setup checklist, command sheet, custom commands, settings, recent actions. |
| `voice/CommandParser.kt` | Pure command, repeat, target-number and note-dictation rules, plus grammar phrases (JVM tested). |
| `voice/OfflineSpeechEngine.kt` | On-phone Vosk capture loop, grammar modes, dictation and partial/final results. |
| `voice/VoiceCommandService.kt` | Foreground service, fast command routing, fallback speech recognizer, notification and pill state. |
| `accessibility/ScrollSayAccessibilityService.kt` | Foreground app detection, taps, swipes, direct commands, custom commands and ad blocking. |
| `accessibility/ShareFlow.kt` | Numbered share picker, comment and reply flows, typing, sending and timers. |
| `accessibility/ShareSheetScanner.kt` | Share-sheet context checks, row rules and exclusions. |
| `accessibility/AppProfiles.kt` | Per-app button, reply, save, repost and ad labels. |
| `overlay/OverlayController.kt` | Custom-drawn pulsing listening pill and numbered share overlay. |

CI: [`.github/workflows/android.yml`](.github/workflows/android.yml) runs unit tests, builds a signed release APK, checks the signature and version, uploads an artifact, and publishes a GitHub Release on `v*` tags. Signing secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.

### Test coverage

The JVM tests cover:

- command phrases, repeats, multi-scroll, up/down direction, navigation, playback, volume, brightness, 2x, off/start/restart and custom phrases;
- aliases that the small speech model hears, such as `on save` and `on repost`;
- reply-to-number phrases;
- that every phrase in the small command grammar parses to a command, plus wake-word rules;
- grammar target parsing from digits, words and ordinals;
- note, comment and reply dictation with partial results, cumulative partials, duplicate finals, "send", "post", "reply", trailing send words, trailing cancel words and spoken emoji names;
- the ad-skip guard (minimum gap, same-ad cooldown, retry limit, per-minute cap);
- app package detection, label-rule boundaries, save/repost/reply rules, navigation rules and share-sheet package detection.

Accessibility traversal, the share flow, real overlays and the UI are not covered by automated tests in this release because they need a real Android device and another app's screen.

---

## Credits

- Speech recognition: [Vosk](https://alphacephei.com/vosk/) and `vosk-model-small-en-us-0.15`, Apache 2.0, Alpha Cephei.
- Bundled fonts: **Bowlby One** and **Manrope**, SIL Open Font License. License texts are in [`licenses/`](licenses/).
