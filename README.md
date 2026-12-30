# MyTwin

An Android app that drafts replies to your messages in your own tone, matched to how you write to each person.

When someone you have switched on messages you, MyTwin reads the notification, asks the AI provider you chose for a draft, and shows it as a pop-up notification. You send it now or later, edit it, or swipe it away. **Nothing is sent without your tap**, either now or at a time you pick, unless you switch on an [away note](#away-notes) that you set to send by itself.

There is no MyTwin server, and you bring your own AI provider.

There are two editions, built from the same code. This page describes the **personal** edition, which you install yourself. The **Play** edition is for Google Play and leaves out what Google restricts: SMS and reading open chats. See [Publishing the Play edition](docs/play-release.md).

## Status

Early version (0.1). It has not been checked on a real phone with real chats yet.

| Channel | Drafts from new messages | Past messages | Reading the open chat |
|---|---|---|---|
| SMS | Yes | Read from the phone | Not needed |
| WhatsApp | Yes | Import a chat export | Built, but not yet checked against the real app |
| Messenger | Yes | Import a Facebook download | Not built yet |
| Instagram | Yes | Import an Instagram download | Not built yet |

Group chats are ignored. RCS messages are missing from SMS history, because Android does not keep them in the SMS store.

## What it does

- **Learns your tone per person.** It builds a short style profile from your past replies, which you can read and rewrite. For people with little history it uses a general profile of how you write, which you can see and change in **Setup**. Profiles you haven't edited are rebuilt as you write more.
- **Avoids sounding like an AI.** It measures how long your messages usually are and how often you use full stops, capitals and emoji, and keeps drafts within that. If someone asks whether an AI is writing, the draft leaves the answer to you.
- **Learns from your edits.** Drafts you changed before sending are used as examples for later ones.
- **Doesn't guess facts.** If a reply needs something only you know, the draft has a gap like `[time]`, and you fill it in before sending.
- **Changes tone in one tap.** Funny, Sarcastic, Emotional, "Emotional, then funny", Warmer, More formal or Shorter, with Undo. It applies to that one draft, and also works in the box over the current app.
- **Takes direction.** Type what you want to say, like "yes, but after 6", and the draft is rewritten that way in your tone. This also works in the box over the current app.
- **Uses your notes.** Write down facts about a person in **Contacts**, or about yourself in **Setup**, so drafts have fewer gaps.
- **Offers choices.** Each draft can come with two alternatives.
- **Stays quiet when there is nothing to answer.** Reactions, missed calls, and photos or voice notes without text get no draft. This goes by the English wording chat apps use, so other languages are not caught.
- **Sends later.** One tap on "Send in ~4 min" sends the reply after about the time you usually take to answer that person, or as long as typing it would take. **Later** in the edit box offers other times, up to 24 hours. See [Timed replies](#timed-replies).
- **Works over the app you are in.** You can send from the notification or edit in a box on top of the current app. If the chat app no longer accepts a reply, one tap copies the text and opens that app.
- **Links the same person across apps**, so their chats share tone and context.

## Timed replies

A timed reply sends exactly the text you approved, once. MyTwin holds it and asks you instead if:

- a new message comes in first,
- you opened the chat and MyTwin can't see whether you answered,
- it is more than 10 minutes late, for example because the phone was off.

It also asks you first if the reply was written while an away note was on that has ended since.

It is cancelled if you already answered, or if you switched off the contact or platform.

Replies go out through the chat app's own notification. Seconds or minutes should usually work. After hours, a restart, or opening the chat, the chat app may no longer accept one. MyTwin then tells you and offers to copy the text.

## Away notes

For hours when you can't keep in touch, such as college or work. Save a note once, then switch it on at the top of **Drafts** when you need it. It ends by itself at its end time, or earlier with **Turn off**. While it is on, replies to everyone you have switched on can mention it.

Each note says what MyTwin does when someone writes:

| Setting | What happens |
|---|---|
| Draft only | The draft mentions the note. You tap Send |
| Sends my text | Each person gets your own text once, word for word. The AI's draft waits for your tap |
| Sends AI replies | The AI's reply goes out without you reading it, at most 5 per person |

With **Sends AI replies**, people get your own text instead, once, when the reply has a gap, the message is urgent, there is little history with them, the AI fails, or 5 replies have gone out. Your private notes are not given to the AI for these replies. Each one leaves a silent notification showing what was sent.

Nothing goes out by itself if you opened or answered the chat, or for messages from before you switched the note on. The phone has to be on and online.

**WhatsApp's terms forbid automatic messages**, so your account could be restricted. The Play edition has **Draft only**.

## Set it up

You need a phone with Android 12 or later, and an AI provider.

1. Build and install the app (see below).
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

## Privacy

**There is no MyTwin server, so its makers can't see your messages, contacts, drafts or API keys.** There is no account, and no ads, analytics or crash reporting. The app connects only to the AI provider you set up, directly from your phone and with your own API key. That provider does receive messages, as described below.

The app says this on its first launch, and again under **Setup > Where your messages go**. If you change what is stored or sent, update `PrivacyScreen.kt`, `docs/privacy-policy.md` and this section too.

- Everyone is off by default. Until you switch someone on, MyTwin keeps their name, the app they used and when they wrote, but not their new messages, and sends nothing to the AI when they write. Chats you import are stored either way.
- For people you switch on, their name, new messages, recent conversation, samples of your past replies, drafts you changed and your notes about them go to the AI provider you chose. Your notes about yourself go with every draft, whoever it is for, and so does your away note while it is on. The general style profile is built from samples of your messages to everyone you have switched on. With a custom server, this goes only to that server.
- MyTwin also uses Android's exact alarm and start-after-restart permissions, only for timed replies. Android grants both without asking.
- Messages, drafts and notes stay in the app's private storage and are excluded from Android backups. API keys are also encrypted with the Android Keystore.
- Messages that look like one-time codes are skipped. The check matches common English wording, so it can miss some.
- The accessibility service only reads. It never taps, types or scrolls, and it skips password fields and half-typed messages.
- **Setup > Delete all data** removes everything on the phone, including API keys. It cannot remove what your AI provider already received.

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
| `draft` | From incoming message to draft, notification and send, now or later |
| `ui` | Screens |

What differs between the editions is in `app/src/personal/` and `app/src/play/`, mainly in each `Edition.kt`.

To support Messenger or Instagram screen reading, turn on **Save masked layouts** in Setup, open a chat, and write a reader for the saved layout to replace `PendingScreenReader`.

Never commit real chat data. Keep exports in `/private/`, which git ignores.
