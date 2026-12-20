# Progress

- Original integrated checkpoint `d047982d` restored exactly; native modules,
  lockfile and all 42 original app + 20 mock relay cases preserved.
- Prior complete-branch source `769472972a964aa71af38827dee1227281490253` added
  saved manual guides, the Arrow-local calculator, inert chat formatting and
  clipboard controls. Default branch and releases were left alone.
- GitHub run [50452372345](https://github.com/Anmol2k5/Arrow-APK/actions/runs/50452372345)
  passed dependency installation, all tests, Expo native autolinking, release JS
  bundling and ARM64 assembly. V2 signature was verified but the report parser
  rejected the new apksigner format, so no APK artifact was published.
- CI-only commit `9139724f99922e6266f680602184a4d67746f4e1` corrected the parser
  without weakening certificate checks. Its run
  [50453744064](https://github.com/Anmol2k5/Arrow-APK/actions/runs/50453744064)
  passed signature/alignment but stopped because the finished APK used a
  shortened inspector resource path. The next verifier follows the exact
  compiled manifest resource ID through the binary resource table before
  checking the existing narrow permissions.
- The six-lane integration adds manual task planning, custom crop/label
  lookup, in-app navigation and launcher access, opt-in conversation snapshots,
  offline voice controls, and new mock-tested provider options. See the
  matrix for actual scope. No physical handset or paid provider call yet.

- A further integration pass added a bilingual manual Display timeout recipe,
  user-initiated native Battery Saver before/after readback, user-written local
  conversation summaries with lossless v1 migration, and reviewed redacted
  activity export. Original guides, workspaces, data path and permissions
  remain intact.

- Added fixed, individually confirmed Play/AOSP Calculator and YouTube app
  openings. Foreground focus, exact native target, expiry and one-use guard
  are checked before handing the intent to Android; no privileged action.


## Freedive reference follow-up

- Verified Freedive revision `d1e666ce5cb746664aa96237515988d796b8e671` and MIT notice; examined source, distribution variants, tests and reference documentation.
- Adapted ideas without copying Freedive runtime or branding: independent Clock Timer screenshot guidance, bounded foreground countdown/re-observation, draggable compact in-app launcher/card, explicit foreground local speech session, DeepSeek, and compatible-relay provider guidance.
- Added a separately gated official Gemini Nano foreground text integration. Preserved the base APK's minSdk24 and existing package/signing configuration; optional profile uses minSdk26 or higher and Android's available model only.
- See [Freedive audit](docs/freedive-integration.md) and [third-party notices](THIRD_PARTY_NOTICES.md). No external gesture engine, continuous screen capture or background microphone. Exact integrated packaging requires CI; device/provider verification remains separate.

## Phone control, drawing and teaching product follow-up

- Resumed exact public branch head `ab755105e1dbe3ff6044354b1f610ef60d92e7fb`.
  The parent changes only test infrastructure; this revision changes the
  installed application in all three requested areas.
- Five independent product lanes implemented native/voice phone commands,
  animated scene rendering, teaching interaction, and lesson/narration
  ownership. The sixth lane owns build verification and emulator regressions.
- The versionCode is now 4; the package name and repository signing policy are
  unchanged. Builds and snapshots must use an exact Git checkpoint, not the
  earlier APK. See the [feature matrix](FEATURE_STATUS.md), [test report](TEST_REPORT.md)
  and [Android device checklist](docs/android-phone-and-teach-validation.md).
