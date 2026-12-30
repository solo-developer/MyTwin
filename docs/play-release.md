# Publishing the Play edition

MyTwin is built in two editions from the same code:

| | `personal` | `play` |
|---|---|---|
| For | Your own phone | Google Play |
| App ID | `com.mytwin` | `com.mytwin.app` |
| SMS, reading open chats | Yes | Not in the app at all |
| Asks for agreement before reading anything | No | Yes |
| Report a draft | No | Yes |
| Signed with | This computer's debug key | Your upload key |

The differences are in `app/src/personal/` and `app/src/play/`, mainly in each `Edition.kt`. Everything else is shared.

## Before the first upload

1. **Check that the app ID is free.** It is `com.mytwin.app`, and can never change after the first upload. Play Console says so when you upload if another app already has it.
2. **Create an upload key** and keep a copy somewhere safe, outside this project:

   ```sh
   keytool -genkeypair -keystore mytwin-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```

3. **Publish the privacy policy.** Fill in the parts in [brackets] in [privacy-policy.md](privacy-policy.md), read it through, and put it on a public web page.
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
   privacyUrl=https://...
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
- **AI-generated content:** say that the app writes text with AI and has a report button.
- **Listing:** say that MyTwin is not connected to WhatsApp or Meta, and don't use their logos.

## Known risks

- WhatsApp's terms forbid auto-messaging, and in 2018 it sent legal letters to apps that replied through notifications. The Play edition needs a tap for every reply, but WhatsApp or Google could still object.
- Google plans limits on access to devices on the home network from August 2027. That may affect custom servers.

## Keep it publishable

Google checks what an app contains, not only what is switched on. Don't move anything from `app/src/personal/` into the shared code, and keep `Edition.canAutoSend` false in `app/src/play/`: away notes must not send by themselves there. A device test, `onlyDeclaresWhatTheEditionMayUse`, fails if a restricted permission or the accessibility service gets in.
