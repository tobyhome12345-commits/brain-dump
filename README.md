# Brain Dump

An Android app that sorts a messy ramble into lists that the AI makes up itself. The AI runs on the phone.
There are no servers, accounts or ads; the internet is only used to download the AI model once.
It reminds you about things with a date, and keeps everything on the phone.

**[Download the latest APK](https://github.com/tobyhome12345-commits/brain-dump/releases/latest/download/brain-dump.apk)**

## The AI model

[Qwen3-1.7B, 4-bit](https://huggingface.co/litert-community/Qwen3-1.7B) (977 MB, Apache 2.0, no login), run with
[LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM). The download is pinned to one revision and checked by SHA-256.
Qwen3-0.6B and Qwen3.5-0.8B were tried on the same rambles; both mixed up lists or got stuck repeating themselves.

## How a sort works

1. A long ramble is split into parts of up to 900 characters.
2. `Matcher` picks up to 8 saved items that could be related: ones that share words, then the newest.
3. The model gets the note and those items, numbered, and replies with actions: ADD, UPDATE or REMOVE. LiteRT-LM only lets
   it write JSON that fits the schema.
4. `ReplyReader` checks the JSON again. Actions that don't quote the note are ignored, and made-up words are thrown away.
5. `Sorter` checks each action. The code must agree with the model about which saved item is meant, and a REMOVE needs words
   that say something is cancelled. If it isn't clear which item is meant, nothing saved changes and the words become a new item.
6. `WhenParser` turns the date and time words into a real date. The model never works out dates.
   It reads repeats too ("every Friday", "every year for the next 5 years").
7. A broken reply is retried once, then the app shows an error and keeps the text.

The result is saved straight away, with Undo for 8 seconds. Every original dump is kept too.

After that, `Filer` asks the model a separate small question: which list does each new thing belong in? It uses a list that
already exists or makes up a new one. There are no built-in lists, and vague names like "Tasks" are refused. The model only
picks a name here, so it can't change the things themselves. If it fails, they stay saved without a list and are tried again later.

"Ella isn't family" or "move judo to Clubs" is about a list, not a new thing. `ListTalk` spots that in plain code before the AI sees
the dump. It only acts when both a saved thing and its list are named. The list it was taken out of is remembered, so `Filer` never puts
it back there.

## Reminders

`core/Reminders.kt` decides who is reminded and when, with no Android in it. `remind/Alarms.kt` sets one alarm, for the soonest
reminder, and works everything out again whenever something saved, the settings, the clock or the time zone changes, and after a
restart or an app update.

- Each time something happens gets one reminder. What was sent is written down before it's shown, so it can't come twice.
- It uses `setAlarmClock`, the only kind of alarm Android never delays. That shows a small alarm icon in the status bar.
  The other exact kind can only go off [once every 9 minutes](https://developer.android.com/training/monitoring-device-state/doze-standby) while the phone is asleep.
- `USE_EXACT_ALARM` is allowed as soon as the app is installed. Google Play limits it to calendar and alarm apps, but this isn't in the Play Store.
- Until the first unlock after a restart, the saved lists can't be read. Only the times of the next reminders are kept outside them,
  so a "You have a reminder" stand-in shows until then.
- Samsung [puts apps to sleep](https://developer.samsung.com/mobile/app-management.html) after about 3 days without use, which restricts their alarms.
  Apps can't check that list, so the Reminders check screen shows the steps and opens the page.

`ci/reminders.py` checks all this on an Android emulator: app closed, phone asleep, restarted, still locked, app updated, clock and time zone changed.
An emulator isn't a Samsung phone, so Samsung's own battery rules can only be tested on one.

## Backup

Settings > Save a backup writes the saved things, original dumps, draft and reminder settings as JSON to a file the person picks.
`data/Backup.kt` checks a file completely before anything is replaced, and loading can be taken back until the app closes.

## Code

- `core/`: prompt, matching, checks, dates and the downloader. Plain Kotlin.
- `app/`: screens, storage and the LiteRT-LM engine (GPU first, then CPU). `data/Upgrade.kt` converts older versions' data.
- `app/src/sharedTest/`: the fake AI, only used in tests.

```
./gradlew :core:test :app:testDebugUnitTest      # screenshots go to app/build/screenshots
```

## Testing the real AI

`ci/ai-tests.sh` runs the real model file through the app's own prompt, settings and checks on a desktop CPU (needs Java 25):

```
ci/ai-tests.sh model.litertlm practice    # 88 tests used for improving it
ci/ai-tests.sh model.litertlm secret      # 42 tests that only report pass or fail
ci/ai-tests.sh model.litertlm must        # the 12 that must always pass
```

Putting `[ai-tests]` in a commit message runs all of them on GitHub, split over several machines.

Version 1.3 on Qwen3-1.7B: 86 of 88 practice, 40 of 42 secret, must-pass 12 of 12 five times in a row, no wrong item changed.
Known weak spot: it sometimes makes two lists that mean the same, like "Education" and "School".

The secret tests must not be used for tuning. If one has to be opened to find a problem, replace it with a new one.
The debug screen's **Run AI tests** button runs the 12 must-pass tests on the phone, with made-up items only.

## Releases

Every push runs the tests, then builds a signed APK and publishes it to Releases. The signing key is in the
`SIGNING_KEY` secret (`password:base64-of-PKCS12`). All versions must use the same key, or updates won't install.
