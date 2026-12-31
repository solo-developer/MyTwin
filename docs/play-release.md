# Publishing the Play edition

MyTwin is built in two editions from the same code:

| | `personal` | `play` |
|---|---|---|
| For | Your own phone | Google Play |
| App ID | `com.mytwin` | `com.mytwin.app` |
| WhatsApp, Messenger, Instagram, Teams | Yes | Yes |
| Ask to run in the background with one tap | Yes | Yes |
| SMS, reading open chats | Yes | Not in the app at all |
| Viber | Yes | No |
| Away notes that send by themselves | Yes | No, draft only |
| Asks for agreement before reading anything | No | Yes |
| Report a draft | No | Yes |
| Signed with | This computer's debug key | Your upload key |

## Why some features stay out

Checked against Google's policy pages on 1 January 2027.

| Left out | Why |
|---|---|
| SMS | An app that isn't the default SMS app may read SMS only for [listed uses](https://support.google.com/googleplay/android-developer/answer/10208820). Drafting replies isn't one, and "personality profiling" is listed as not allowed. Reading SMS through notifications instead is a risk too: Google [forbids other ways](https://support.google.com/googleplay/android-developer/answer/16558241) of getting SMS data. |
| Away notes that send by themselves | Apps may not send messages without [letting the user confirm the text and who gets it](https://support.google.com/googleplay/android-developer/answer/9899034). WhatsApp's terms also forbid automatic messages. |
| Viber | Google refuses apps that use a service [against its terms](https://support.google.com/googleplay/android-developer/answer/16559646), and Viber's [Fair Usage Policy](https://www.viber.com/en/terms/fair-usage-policy/) restricts AI and automated tools. |
| Exact alarms without asking | `USE_EXACT_ALARM` is meant for alarm clocks and calendars. The Play edition asks the user in Setup instead, so timed replies still work. |
| Reading open chats | Not clearly forbidden and not clearly allowed. It needs [its own agreement screen and a declaration](https://support.google.com/googleplay/android-developer/answer/10964491) in Play Console, and Google can refuse it. |

The differences are in `app/src/personal/` and `app/src/play/`, mainly in each `Edition.kt`. Everything else is shared.

## Before the first upload

1. **Check that the app ID is free.** It is `com.mytwin.app`, and can never change after the first upload. Play Console says so when you upload if another app already has it.
2. **Create an upload key** and keep a copy somewhere safe, outside this project:

   ```sh
   keytool -genkeypair -keystore mytwin-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```

3. **Check the privacy policy.** GitHub Pages publishes [privacy-policy.md](privacy-policy.md) from the `docs` folder on `main`, so every pushed change goes live: https://solo-developer.github.io/MyTwin/privacy-policy. It promises that reports arrive in Google Sheets and are deleted after 12 months. Change it if you do either differently.
4. **Set up somewhere for reports to arrive.** MyTwin posts JSON to an https address. A free way is a Google Sheet: open Extensions > Apps Script, paste this, and deploy it as a web app that runs as you and that anyone can access.

   ```js
   function doPost(e) {
     SpreadsheetApp.getActiveSpreadsheet().getSheets()[0].appendRow([new Date(), e.postData.contents]);
     return ContentService.createTextOutput("ok");
   }
   ```

   Send one test report from the app and check that it arrives. Then check the sheet regularly.
5. **Create `play.properties`** in the project folder. Git ignores it, because it holds passwords.

   ```properties
   storeFile=C:/path/to/mytwin-upload.jks
   storePassword=...
   keyAlias=upload
   keyPassword=...
   privacyUrl=https://solo-developer.github.io/MyTwin/privacy-policy
   reportUrl=https://...
   ```

## Build

Raise `versionCode` in `app/build.gradle.kts` for every upload, then:

```sh
./gradlew :app:bundlePlayRelease
```

Upload `app/build/outputs/bundle/playRelease/app-play-release.aab`. The build stops if something in `play.properties` is missing.

## In Play Console

- **Testing:** personal developer accounts created after 13 November 2023 need a closed test with at least 12 testers for 14 days in a row.
- **App access:** reviewers need a working AI key, and steps to get a draft: agree, turn on notification access, choose the provider, switch on a contact. Use a key with a low spending limit and remove it after review.
- **Data safety:** declare messages and names as collected. They leave the phone for the AI provider, even though they never reach you. Also declare reports. Don't claim that everything is encrypted in transit: custom servers on a home network can use plain http.
- **Running in the background:** if Google asks, say that MyTwin depends on notifications from other messaging apps, so it can't use push messages of its own. Google's [list of accepted uses](https://developer.android.com/training/monitoring-device-state/doze-standby) includes that case.
- **AI-generated content:** say that the app writes text with AI and has a report button.
- **Listing:** say that MyTwin is not connected to WhatsApp, Meta or Microsoft, and don't use their logos.

## Known risks

- WhatsApp's terms forbid auto-messaging, and in 2018 it sent legal letters to apps that replied through notifications. The Play edition needs a tap for every reply, but WhatsApp or Google could still object.
- Google plans limits on access to devices on the home network from August 2027. That may affect custom servers.

## Keep it publishable

Google checks what an app contains, not only what is switched on. Don't move anything from `app/src/personal/` into the shared code, and keep `Edition.canAutoSend` false in `app/src/play/`: away notes must not send by themselves there. A device test, `onlyDeclaresWhatTheEditionMayUse`, fails if a restricted permission or the accessibility service gets in.
