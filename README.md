# Brain Dump

An Android app that sorts a messy ramble into To-dos, Ideas and Reminders. The AI runs on the phone.
There are no servers, accounts or ads; the internet is only used to download the AI model once.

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
7. A broken reply is retried once, then the app shows an error and keeps the text.

The result is saved straight away, with Undo for 8 seconds. Every original dump is kept too.

## Code

- `core/`: prompt, matching, checks, dates and the downloader. Plain Kotlin.
- `app/`: screens, storage and the LiteRT-LM engine (GPU first, then CPU). `data/Upgrade.kt` converts version 1.0's data.
- `app/src/sharedTest/`: the fake AI, only used in tests.

```
./gradlew :core:test :app:testDebugUnitTest      # screenshots go to app/build/screenshots
```

## Testing the real AI

`ci/ai-tests.sh` runs the real model file through the app's own prompt, settings and checks on a desktop CPU (needs Java 25):

```
ci/ai-tests.sh model.litertlm practice    # 42 tests used for improving it
ci/ai-tests.sh model.litertlm secret      # 20 tests that only report pass or fail
ci/ai-tests.sh model.litertlm must        # the 5 that must always pass
```

Version 1.1 on Qwen3-1.7B: 42 of 42 practice, 20 of 20 secret, must-pass 5 of 5 five times in a row, no wrong item changed.

The secret tests must not be used for tuning. If one has to be opened to find a problem, replace it with a new one.
The debug screen's **Run AI tests** button runs the 5 must-pass tests on the phone, with made-up items only.

## Releases

Every push runs the tests, then builds a signed APK and publishes it to Releases. The signing key is in the
`SIGNING_KEY` secret (`password:base64-of-PKCS12`). All versions must use the same key, or updates won't install.
