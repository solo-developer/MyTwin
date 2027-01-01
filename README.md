# MyTwin

An Android app that drafts replies to your messages in your own tone, matched to how you write to each person.

When someone you have switched on messages you, MyTwin reads the notification, asks the AI provider you chose for a draft, and shows it as a pop-up notification. You send it now or later, edit it, or swipe it away. **Nothing is sent without your tap**, either now or at a time you pick, unless you switch on an [away note](#away-notes) that you set to send by itself.

There is no MyTwin server, and you bring your own AI provider.

There are two editions, built from the same code. This page describes the **personal** edition, which you install yourself. The **Play** edition is for Google Play and leaves out SMS, reading open chats, Viber, and away notes that send by themselves. See [Publishing the Play edition](docs/play-release.md).

**[Download MyTwin 0.1 (APK, 73 MB)](https://github.com/solo-developer/MyTwin/releases/download/v0.1/MyTwin-0.1-personal.apk)** for Android 12 or later, then follow [Set it up](#set-it-up). Other versions are under [Releases](https://github.com/solo-developer/MyTwin/releases).

## Screenshots

From the personal edition. The people and messages are made up.

| A draft pops up | Edit it over the current app | All waiting drafts |
|:---:|:---:|:---:|
| <img src="screenshots/popup.png" width="240" alt="A notification with a draft reply and the buttons Send, Send in about 4 minutes, and Edit"> | <img src="screenshots/edit-box.png" width="240" alt="A box over the home screen with the message, the draft, tone buttons and two alternatives"> | <img src="screenshots/drafts.png" width="240" alt="The Drafts screen with the MyTwin switch, an away note and two drafts"> |
| **Change the tone or say what you want** | **Send it later** | **Keep a usual tone for a person** |
| <img src="screenshots/reply.png" width="240" alt="A draft with tone buttons, a field to tell the AI what to say, and two alternatives"> | <img src="screenshots/send-later.png" width="240" alt="Times to send the reply, starting with about 3 minutes, which is usual for this person"> | <img src="screenshots/usual-tone.png" width="240" alt="A contact's page with Funny chosen as the usual tone, and notes about the person"> |
| **Choose who gets drafts** | **Write an away note** | **See who wrote while you were away** |
| <img src="screenshots/contacts.png" width="240" alt="The contact list with a search field, app filters and a switch for each person"> | <img src="screenshots/away-note.png" width="240" alt="An away note with its text, end time and what happens when someone writes"> | <img src="screenshots/welcome-back.png" width="240" alt="A list of who wrote during an away note, what was sent for you and who still needs an answer"> |

## Status

Early version (0.1). It has not been checked on a real phone with real chats yet.

| Channel | Drafts from new messages | Past messages | Reading the open chat |
|---|---|---|---|
| SMS | Yes | Read from the phone | Not needed |
| WhatsApp | Yes | Import a chat export | Built, but not yet checked against the real app |
| Messenger | Yes | Import a Facebook download | Not built yet |
| Instagram | Yes | Import an Instagram download | Not built yet |
| Teams | Yes, once switched on in **Setup**. Not yet checked against the real app | No import | Not built |
| Viber | Yes, once switched on in **Setup**. Not yet checked against the real app | No import yet | Not built |

Group chats are ignored. RCS messages are missing from SMS history, because Android does not keep them in the SMS store.

## What it does

- **Learns your tone per person.** It builds a short style profile from your past replies, which you can read and rewrite. For people with little history it uses a general profile of how you write, which you can see and change in **Setup**. Profiles you haven't edited are rebuilt as you write more.
- **Avoids sounding like an AI.** It measures how long your messages usually are and how often you use full stops, capitals and emoji, and keeps drafts within that. If someone asks whether an AI is writing, the draft leaves the answer to you.
- **Learns from your edits.** Drafts you changed before sending are used as examples for later ones.
- **Doesn't guess facts.** If a reply needs something only you know, the draft has a gap like `[time]`, and you fill it in before sending.
- **Changes tone in one tap.** Funny, Sarcastic, Emotional, "Emotional, then funny", Warmer, More formal or Shorter, with Undo. It applies to that one draft, and also works in the box over the current app.
- **Keeps a tone for each person.** Under **Usual tone** on a contact's page, pick one of these tones for every new draft to them, such as always sarcastic with one friend. It still goes by how you write to them. The AI is told to drop it when a message is serious, and replies an away note sends by itself don't use it. A tone or request on a single draft comes first.
- **Takes direction.** Type what you want to say, like "yes, but after 6", and the draft is rewritten that way in your tone. This also works in the box over the current app.
- **Uses your notes.** Write down facts about a person in **Contacts**, or about yourself in **Setup**, so drafts have fewer gaps.
- **Offers choices.** Each draft can come with two alternatives.
- **Stays quiet when there is nothing to answer.** Reactions, missed calls, and photos or voice notes without text get no draft. This goes by the English wording chat apps use, so other languages are not caught.
- **Sends later.** One tap on "Send in ~4 min" sends the reply after about the time you usually take to answer that person, or as long as typing it would take. **Later** in the edit box offers other times, up to 24 hours. See [Timed replies](#timed-replies).
- **Reminds you.** It tells you when a message has waited too long for an answer, and if you like, when you promised something. See [Reminders](#reminders).
- **Works over the app you are in.** You can send from the notification or edit in a box on top of the current app. If the chat app no longer accepts a reply, one tap copies the text and opens that app.
- **Links the same person across apps**, so their chats share tone and context.

## Turn MyTwin off

If you have no working API key, or just want a break, use the **MyTwin** switch at the top of **Drafts**. While it is off:

- There are no drafts, no requests to your AI provider, and nothing is sent by itself. The one exception is **Save and test** in **AI**, which sends a made-up message, so you can check a new key first.
- Messages from people you switched on are still stored, so MyTwin keeps learning how you write.
- Drafts that were already waiting stay, and you can still send them. Timed replies go back to normal drafts.
- An away note that is on ends. It doesn't come back by itself.
- You are still reminded of things you promised, but not of unanswered messages.

When you switch it on again, MyTwin drafts for messages that are still waiting in your notifications.

There is also a Quick Settings tile. Swipe down twice, tap the pencil, and drag **MyTwin** into the panel.

## Timed replies

A timed reply sends exactly the text you approved, once. MyTwin holds it and asks you instead if:

- a new message comes in first,
- you opened the chat and MyTwin can't see whether you answered,
- it is more than 10 minutes late, for example because the phone was off.

It also asks you first if the reply was written while an away note was on that has ended since.

It is cancelled if you already answered, or if you switched off the contact or platform. If you turn MyTwin itself off, the reply goes back to being a normal draft.

Replies go out through the chat app's own notification. Seconds or minutes should usually work. After hours, a restart, or opening the chat, the chat app may no longer accept one. MyTwin then tells you and offers to copy the text.

## Away notes

For hours when you can't keep in touch, such as college or work. Save a note once, then switch it on at the top of **Drafts** when you need it. It ends by itself at its end time, or earlier with **Turn off**. While it is on, replies to everyone you have switched on can mention it.

Each note says what MyTwin does when someone writes:

| Setting | What happens |
|---|---|
| Draft only | The draft mentions the note. You tap Send |
| Sends my text | Each person gets your own text once, word for word. The AI's draft waits for your tap |
| Sends AI replies | The AI's reply goes out without you reading it, at most 5 per person |

With **Sends AI replies**, people get your own text instead, once, when the reply has a gap, the message is urgent, there is little history with them, the reply contains an email or phone number, the AI fails, or 5 replies have gone out. Your private notes are not given to the AI for these replies. Each one leaves a silent notification showing what was sent.

Nothing goes out by itself if you opened or answered the chat, or for messages from before you switched the note on. The phone has to be on and online.

**WhatsApp's terms forbid automatic messages**, so your account could be restricted. The Play edition has **Draft only**, and so do Teams and Viber, whatever the note says.

When a note ends, MyTwin tells you who wrote meanwhile. The list at the top of **Drafts** shows what was sent for you and who still needs an answer. "Maybe answered" means you may have replied in the chat app itself, where MyTwin couldn't see it.

## Reminders

Set these under **Setup > Reminders**. They never send anything to anyone.

- **Messages you haven't answered** (on at first). If a draft still waits after 3 hours, you get its notification once more. You can choose 1 or 6 hours instead. Urgent messages take 30 minutes. A draft you dismissed or swiped away gets no reminder, and neither does one whose time comes while an away note is on.
- **Things you promised** (off at first). After each reply you send from MyTwin, the AI is asked whether you promised something, such as "I'll send it tonight". You are reminded in time, and the promise stays listed under **Drafts** until you tap **Done**. This costs one more small AI request for each reply. Replies typed in the chat app are not checked.

Nothing comes between 22:00 and 8:00. MyTwin also stays quiet when it can't tell whether you already answered: when the chat app's notification is gone and it hasn't seen the open chat since. Reminders can be some minutes late.

## Backup

Your data is left out of Android's backups, so it would be lost with the phone. **Setup > Your data > Back up** saves it to a file you can keep anywhere.

- **In it:** people with their profiles, notes and usual tone, messages, sent replies, promises, away notes and settings.
- **Not in it:** the AI provider and API keys, open drafts and timed replies.
- The file is encrypted with your password (AES-256-GCM, key from PBKDF2 with 600,000 rounds). **A forgotten password can't be recovered.**
- **Restoring replaces everything in MyTwin.** If the file can't be read completely, nothing changes. On a new phone, set up the permissions and the AI provider again.
- The Play edition can open a backup of the personal one. It leaves out the platforms it doesn't have.

## Set it up

You need a phone with Android 12 or later, and an AI provider.

1. [Download the APK](https://github.com/solo-developer/MyTwin/releases/latest) and open it on your phone. Allow your browser or file manager to install apps if Android asks. You can also [build it yourself](#build).
2. In **Setup**, turn on the permissions. Only the first is required:

   | Permission | Why |
   |---|---|
   | Read message notifications | To see new messages |
   | Show notifications | To show you drafts |
   | Read SMS history | To learn your tone from past texts |
   | Read open chats (accessibility) | To see replies you type in the chat app itself |
   | Run in the background | Some phones stop apps to save battery |

   If a setting is greyed out, open MyTwin's App info, tap the menu and choose **Allow restricted settings**.
3. In **AI**, set up a provider, tap **Save and test**, then select it.
4. In **Contacts**, switch on the people you want drafts for. They appear after they message you or after you import a chat.

### AI providers

| Provider | What you enter |
|---|---|
| Claude | API key |
| OpenAI | API key and model name |
| Gemini | API key and model name |
| DeepSeek | API key. Starts with `deepseek-flash` |
| Grok | API key. Starts with `grok-4.7` |
| Custom server | Address and model name of any OpenAI-compatible server, such as Ollama. The key is optional |

One provider is active at a time. If it fails, MyTwin shows the error and never switches to another. Plain `http` addresses are accepted only for your home network.

DeepSeek's privacy policy says it stores data in China and may use it to train its models. The Grok API keeps requests for 30 days.

### Import past chats

- **WhatsApp:** open the chat, tap the menu, then More > Export chat > Without media, and choose MyTwin.
- **Messenger and Instagram:** request a download of your information with messages only, in JSON format. Then pick the zip file in **Contacts**.

### Microsoft Teams

Teams is off until you switch it on under **Setup > Platforms**. Check first that your work or school allows its messages to go to your AI provider.

- Your organisation can hide message text in Teams notifications. MyTwin then has nothing to read.
- Teams may hold back phone notifications while you use it on a computer. To change that, turn off **When active on other devices** in the Teams app's notification settings.
- MyTwin can't see replies you type in Teams itself.

### Viber

Viber is off until you switch it on under **Setup > Platforms**. **Its [Fair Usage Policy](https://www.viber.com/en/terms/fair-usage-policy/) restricts bots, AI and other automated tools**, so your account could be restricted even though every reply there needs your tap. Read it before you switch Viber on.

- Keep **Show message preview** on in Viber's notification settings. Without it, MyTwin has nothing to read.
- MyTwin can't see replies you type in Viber itself.
- Past Viber chats can't be imported yet. To share tone and context, link the person to their chats in another app under **Contacts**.

## Privacy

**There is no MyTwin server, so its makers can't see your messages, contacts, drafts or API keys.** There is no account, and no ads, analytics or crash reporting. The app connects only to the AI provider you set up, directly from your phone and with your own API key. That provider does receive messages, as described below.

The app says this on its first launch, and again under **Setup > Where your messages go**. If you change what is stored or sent, update `PrivacyScreen.kt`, `docs/privacy-policy.md` and this section too.

- Everyone is off by default. Until you switch someone on, MyTwin keeps their name, the app they used and when they wrote, but not their new messages, and sends nothing to the AI when they write. Chats you import are stored either way.
- For people you switch on, their name, new messages, recent conversation, samples of your past replies, drafts you changed, your notes about them and the tone you picked for them go to the AI provider you chose. Your notes about yourself go with every draft, whoever it is for, and so does your away note while it is on. The general style profile is built from samples of your messages to everyone you have switched on. With a custom server, this goes only to that server.
- **Emails, phone numbers and other numbers with 7 or more digits never go to the AI as they are**, whichever provider you use. `ContactMask` replaces each one with a placeholder such as `[number 1]`, and the phone puts the real one back into the draft. It goes by patterns, so it can miss details written in words ("asha at gmail dot com"), split over several messages or shorter. Names and street addresses are still sent. Anything new that goes into a prompt must pass through it.
- If you switch on reminders for promises, each reply you send from MyTwin goes to the AI provider once more, with the messages it answers.
- A backup file leaves the app only when you make one, and is encrypted with your password.
- MyTwin also uses Android's exact alarm and start-after-restart permissions, for timed replies. The second one also brings back reminders. Android grants both without asking.
- Messages, drafts and notes stay in the app's private storage and are excluded from Android backups. API keys are also encrypted with the Android Keystore.
- Messages that look like one-time codes are skipped. The check matches common English wording, so it can miss some.
- The accessibility service only reads. It never taps, types or scrolls, and it skips password fields and half-typed messages.
- **Setup > Delete all data** removes everything on the phone, including API keys. It cannot remove what your AI provider already received, or backup files you made.

Other people's messages are in this data too. Consider whether they would be comfortable with it before you switch them on.

## Build

You need JDK 17 or later and the Android SDK (platform 36). Android Studio provides both. If the SDK is not found, set `ANDROID_HOME`.

```sh
./gradlew :app:assemblePersonalDebug          # build the app
./gradlew :app:installPersonalDebug           # install on a phone connected over USB
./gradlew :app:testPersonalDebugUnitTest      # unit tests
./gradlew :app:connectedPersonalDebugAndroidTest   # device tests; use an emulator. Uninstalls the app afterwards, with its data
```

For the Play edition, write `Play` instead of `Personal`. The device tests run on every connected device, so disconnect your phone first.

On Windows Command Prompt or PowerShell, use `.\gradlew.bat`.

Always name the `:app` module when installing. **Never install `:fakechat` on a real phone:** it is an emulator-only stand-in that uses WhatsApp's package name.

### Try it without real accounts

Debug builds can post an imitation chat notification:

```sh
adb shell am broadcast -n com.mytwin/.debug.FakeMessageReceiver --es channel WHATSAPP --es sender Asha --es text Hello
```

## Code layout

The app is written in Kotlin with Jetpack Compose and Room. The main code is in `app/src/main/java/com/mytwin/`:

| Folder | Contents |
|---|---|
| `capture` | Reads chat notifications and sends replies through them |
| `screen` | Reads the open chat through accessibility. The service itself is in `app/src/personal/` |
| `history` | SMS history, WhatsApp and Meta importers, merging of duplicates |
| `data` | Database, preferences, and the rules for what gets stored |
| `ai` | Providers, prompts and encrypted key storage |
| `draft` | From incoming message to draft, notification and send, now or later. Also reminders and the list of who wrote while you were away |
| `backup` | The password-protected backup file |
| `ui` | Screens, and the Quick Settings tile |

What differs between the editions is in `app/src/personal/` and `app/src/play/`, mainly in each `Edition.kt`.

To support Messenger or Instagram screen reading, turn on **Save masked layouts** in Setup, open a chat, and write a reader for the saved layout to replace `PendingScreenReader`.

Never commit real chat data. Keep exports in `/private/`, which git ignores.
