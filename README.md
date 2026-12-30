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
2. The model is limited to replying in JSON that fits a schema.
3. `ReplyChecker` checks the JSON again, and rejects any item with words, dates or numbers that aren't in the ramble.
4. A rejected reply is retried once, then the app shows an error.
5. `LeftOut` lists any phrase that didn't make it into a list.

The ramble is saved to disk as it's typed, and kept after saving.

## Code

- `core/`: prompt, checks, splitting and the downloader. Plain Kotlin.
- `app/`: screens, storage and the LiteRT-LM engine (GPU first, then CPU).
- `app/src/sharedTest/`: the fake AI, only used in tests.

```
./gradlew :core:test :app:testDebugUnitTest      # screenshots go to app/build/screenshots
BRAINDUMP_MODEL=/path/to/model.litertlm ./gradlew :core:test --tests '*RealModelCheck'   # needs Java 25
```

## Releases

Every push runs the tests, then builds a signed APK and publishes it to Releases. The signing key is in the
`SIGNING_KEY` secret (`password:base64-of-PKCS12`). All versions must use the same key, or updates won't install.
