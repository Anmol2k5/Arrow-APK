# Resume Arrow Android

Parent: original integrated commit `d047982d71b5dad3aafb5d3c792afd2aeb816748`, exact tree `14558c5fa8e827ed3ddff4c6f7cc6c91c01b25fa`. The checkpoint ZIP had SHA-256 `96ace7fc090664bd71f97b6bab6ae0ff9a990f9227937a768d2b2f42615863f1`. The accompanying source delivery records the new candidate checkpoint and ZIP digest separately, avoiding self-referential hashes.

## Build path

Do not repeatedly rebuild on the workspace that reset before packaging. With the owner's explicit approval, push the candidate to `Anmol2k5/Arrow-APK:codex/arrow-complete`. Its branch-specific push event is the bootstrap run, without writing to the default branch or Releases. GitHub requires a manually dispatched workflow to be registered on the default branch; `workflow_dispatch` is configured for later use if separately authorized. Do not land it on the default branch merely to start CI.

Use Ubuntu 24.04, Node 24, JDK 17 and the pinned Android packages in `scripts/ci/setup-arrow-android.sh`. The exact npm dependency tree is installed via `npm ci`; Expo generates Android from that tree. The Gradle 9.4.1 wrapper ZIP checksum is checked. Release Gradle enables both OCR scripts and the opt-in read-only Bluetooth Settings Inspector and uses two Gradle workers.

CI uploads `Arrow-AI-Complete-ARM64.apk` only after signature, version, integrity, 16 KiB ZIP alignment, manifest, native ELF libraries, embedded Hermes and OCR checks. Logs and tests are a separate artifact. Compare the checked signer fingerprint and SHA-256 before any installation. The APK uses Expo test signing; no production signing, no keys are included in source or artifacts. A matching test certificate is necessary but not proof of a successful in-place update.

## Running the application

After CI produces the APK, install on a compatible ARM64 Android test device; use Android 13+ for the full test checklist. If there is a signer mismatch, stop rather than deleting existing data. Start **This Phone** without PC pairing or a development server. Offline tools are available independently. For AI requests, set up the owner-controlled HTTPS relay using [relay instructions](vision-relay/README.md), then enter the relay URL/token in Arrow. Keep provider keys on the relay, never in the app, artifact or logs. No provider is deployed by this repository.

Run the [consolidated manual pass](docs/consolidated-android-validation.md) after a verified artifact exists, including one clipboard copy and reopen of a saved manual recipe. Do not describe passing mocked providers as live verification.
