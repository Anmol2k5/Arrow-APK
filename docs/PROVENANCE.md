# Source provenance

- The existing `mobile/` app and pairing notes were imported from `Anmol2k5/Arrow`, branch `codex/arrow-mobile`, commit **9320a959e91979053ebcee92701153bc55aa89a7**, with Git blob hashes checked before editing. Original MIT copyright and notice are preserved in `LICENSE`. Desktop source, old Git history, and account/session data were not copied.
- [Joyride v0.1.18](https://github.com/fundotinc/joyride/tree/v0.1.18), commit **94cde4b89a5819351f4745d2aa5f39949dd54427**, provided design references for the Quick Settings entry and visible pointing. The crop preview, outline renderer, and share flow are an independent implementation. Joyride source, assets, login, microphone, projection and input services are not included.
- A marked crop is generated only from the selected bitmap region. The export is a short-lived, read-only content URI, shared only after user confirmation through Android's chooser. The Desktop companion is not a transport for this crop.
- In the combined application, the companion still needs network access, QR camera and opt-in microphone. The Guide-only APK adds no requested permissions. Do not treat these as the same permission manifest.
