# Buddy offline speech

In the ARM64 Overlay app, stop Buddy, open **Voice options → Offline voice packs** and tap **Offline voice**. Choose English, हिन्दी or Auto and approve the download. Return to Arrow and start Buddy. Wait for Speak now before talking. Android speech is the default. The separate system speech provider and navigation Stop recognizer still use Android. The wake-word listener does not load TinyASR.

English downloads about 34 MiB with VAD, Hindi about 33 MiB. Auto needs both and TinyLID, about 68 MiB total, or 84 MiB unpacked. Files live in app-private no-backup storage. Verified packs are reused. **Remove TinyASR downloads** removes the packs and selects Android. No recorded audio is saved by the recognizer. Commands still use the user's existing planner and sharing choices.

Auto buffers at most six seconds and chooses one language per turn. If the language score is below 0.5 after another sample, Buddy asks for a clearer command. Choose a fixed language for short commands. Mixed-language utterances, accents and names need device testing. Only finalized text enters the command handler. A turn hitting the timeout without end-of-speech is discarded.

## Rebuild and test

The tracked ARM64 library uses the source revision in build.sh and the upstream Apache 2.0 license. On Linux with Rust 1.101.0, aarch64-linux-android installed via rustup and Android NDK 27.1.12297006, run bash native/tinyasr/build.sh from the repo root. An optional first argument points at an existing clean checkout of the pinned revision.

For host testing, build the same checkout with cargo build --release --features c-api. Decompress the four .gz packs referenced in TinyModels.java into a temporary directory. With JDK 17, ffmpeg with flite and the project's Android JSON test jar, run bash native/tinyasr/test.sh /absolute/upstream /absolute/models /absolute/android-json.jar. The smoke test exercises the JNI bridge, synthetic English audio, Hindi model silence, Unicode formatting and partial suppression.

Device checks include an interrupted download, offline cold start, Stop during loading and capture, an interrupted session with another audio owner, a follow-up command, missing packs, deleting packs and switching back to Android. Measure memory and battery on the target phone.
