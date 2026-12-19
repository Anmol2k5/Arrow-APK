# Known issues and boundaries

- No candidate APK until GitHub Actions actually builds and verifies it. Test APK is not Play-signed. No physical Android, signer migration, OEM UI, or live-provider sign-off yet.
- Read-only Bluetooth Inspector is deliberately opt-in and scoped. No general cross-app control, continuous capture, protected-screen data, or floating automation. The actual in-app calculator does not automate a separate calculator app.
- Offline voice depends on installed compatible Hindi/English packs. Full multilingual speech detection, general workflow scripting, local model inference, and a full persistent conversation UI are not included.
- The initial branch build relies on the branch-restricted push trigger. Manual dispatch requires separate default-branch workflow registration; main/Release changes are out of scope.
- Workflow validates declared native package contents but real Android behavior, permissions and clipboard behavior need the one consolidated physical-device test.
