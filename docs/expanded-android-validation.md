# Expanded Android acceptance checklist

Do not use private accounts or live personal data for acceptance. Compilation,
tests of pure modules and interactive Android runs must be recorded separately.

## Install and start

1. Use an ARM64 phone and only one signed APK profile. The standard profile is
   the default; the optional Nano profile is for compatible devices with an
   available AICore model. Both use `com.arrowcompanion.apk` and are alternative
   installations, not separate apps. Match the exact reported APK checksum.
2. On a clean device, launch with no PC pairing or Metro. Check Home → Chat,
   Skills, Activity and Settings; change appearance and System font scale.
3. With a seeded prior Arrow test install and the same test certificate, update
   without uninstalling. Check saved snapshots, preferences, skills and PC
   pairing remain readable. Inspect both app version and package name.
4. With mobile data/Wi-Fi disabled, verify the local calculator, saved drafts,
   memory, screenshot crop, and bundled English/Hindi OCR independently.
   Offline recognition and voice playback require installed OS support.

## Permission and evidence cases

| Case | Procedure | What counts as a pass |
| --- | --- | --- |
| Power settings | Start a verified Battery Saver task; approve the local reading, then change state manually after the reviewed handoff. | Final result is based on a new Android status read. Stale approvals, Stop, and leaving the task do not trigger a deferred handoff. |
| Synthetic dynamic target | Install the separate matching fixture on a test device. Open it through Verified tasks; change the layout between finding and approving. | A changed layout invalidates the previous approval. Fresh, exact targets work only in the controlled fixture. |
| Guide vs Agent | Run Guide in the fixture and act yourself; run Agent separately and approve each synthetic action. Tap Stop midway through a separate run. | Guide performs no taps. Agent acts once per approval and checks fresh screen evidence. No pending step resumes after Stop or process restart. |
| Calculator | If the controlled calculator fixture is present, verify its displayed result through the isolated workflow. Run any third-party/OEM Calculator separately using its normal UI. | Compose, launch and receipt behavior is tested only on the target actually used; one app does not prove arbitrary calculator support. |
| Screenshot and camera | Import a synthetic screenshot, verify crop bounds, OCR and explicit relay review. Separately capture a sample photo, discard, then attach. | Discard sends nothing; no photos become proof of a screen change. No relay request occurs before confirmation. |
| Draft privacy | Compose in Home and choose Review in Chat. Run a skill producing a draft. Preview the text export of a synthetic saved conversation; cancel and retry. | Nothing sends from Home, Skills, or a preview. Only the selected snapshot's previewed text reaches the system share chooser. |
| Encrypted local memory | Save a test note and preferred-app card, search, edit, disable, and enable again. | Only explicit local data appears. Revocation removes or hides prior memory according to the selected operation, with no automatic provider context. |
| Paired PC | Pair to a permitted test PC in a separate session. Start a harmless screen question and background Arrow. | The old stream, screenshot and click offer do not reappear. In-flight click outcome is not conclusively reported after interruption. |
| Relay, speech and Nano | Use opted-in test credentials and synthetic prompts; stop streaming or speech, change focus, run a read-only Nano text question on a supported device. | Cancellation and actual response recorded separately per provider/device. No background microphone, model install, credentials in logs, or fallback. |

## What remains separately qualified

Use `FEATURE_STATUS.md`, `TEST_REPORT.md`, `KNOWN_ISSUES.md` and exact
GitHub Actions evidence for the released revision. Do not infer general app
control, a system-wide overlay, continuous screen capture, provider login,
wake word, production signing, Play approval, or hardware performance from
an APK or a fixture test. Keep manual testing for the consolidated revision.
