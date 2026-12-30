# Arrow local overnight candidate: product acceptance

The source baseline is the last published Ollie/Buddy revision `3a556ae`. The
expected unpublished `8376732` remains inaccessible; see OVERNIGHT_PROGRESS.
Do not conflate the older V12 sibling with the Ollie/Scan product or treat
this candidate as an already verified commercial release.

## Reference review
- TryWani `869954415fd3d31db2bab8026edc5b2ef8bde6b2` (MIT):
  inspected actual Planner.kt. Its separate bounded background planning and
  explicit safe intent IDs informed review of Arrow's existing planner; no new
  code copied.
- Freedive `231a5fb9155ac2b49ae3afd0502310d77be811e8` (MIT):
  inspected AgentRun, AgentEvidence, PlannerJson and FollowUpVoice. Its
  one-goal lifetime, demand for evidence, label-as-untrusted-data handling, and
  bounded dialogue are useful architectural references. Existing pinned MIT
  adaptations and notices remain intact; no new upstream code imported.
- a13n-go `2907c1f1682f6a3227810449a0b5aa7649118576`: inspected actual
  MobileActions and MobileNodes. No LICENSE present at that commit; used
  as an architectural reference only. Arrow deliberately retains its stricter
  reviewed semantic/target and privacy boundaries rather than adopting arbitrary
  gesture coordinates.
- Previous pinned reviews of Ollie, DroidRun/Mobilerun, Joyride, Skydive,
  OpenClicky, Freedive, Poki, and Bob and their existing attribution are in
  THIRD_PARTY_NOTICES.md, docs/OLLIE_BUDDY.md and docs/reference-integration.md.
  This run did not fetch or copy further third-party implementation files.

## Install and permissions (physical phone)
Use the actual verified V25 local APK, if generated; verify signature and
package ID before installing over any existing candidate. Keep an independent
backup of existing app data. On the OnePlus Nord CE 2 Lite 5G Android 14 /
OxygenOS 14 (or another supported phone), start from a fresh install and also
test a normal upgrade preserving approved settings and projects. Complete
Android's visible microphone, overlay and Accessibility enrollment manually.
Do not automate grants or protected screens. Start Buddy, enable local
verification and optionally longer on-device dialogue. Verify visible
notification and immediate Stop. ChatGPT connection is optional; BYOK
planning uses the selected provider, encrypted saved key is optional; text
and separately disclosed Sarvam speech quotas apply. No live key is bundled.

## Controlled device acceptance (no real external side effects)
1. Open two disposable installed apps by name; verify foreground and explicit
   disambiguation. Use a previously unseen app with split tabs and anonymous
   editor/list wrappers. Search an arbitrary public query; verify exact field,
   rendered result, and independently observed selected destination.
2. Use controlled video/audio/search apps: English, Hindi, Hinglish direct
   goals, two-step public labels, correction before dispatch, verified result.
   Repeat query in another explicitly named app after disclosure review.
   Switch to a wrong window while model/review pending and verify no input.
3. Test an unfamiliar nested menu, non-clickable selected tab, duplicate
   labels, disabled control, loading/race, empty results, transient wrong page,
   keyboard, rotation, hierarchy reorder, and app takeover. Safe abstention
   is preferable to a wrong target. Verify native Show Me blue ring alignment
   and read-only Profile/expand/collapse guidance; visually inferred controls
   are not granted automatic input.
4. For bounded multi-scroll, explicitly choose an exact pane and grant
   up to three same-list scrolls. Check the visible countdown and Stop; swap a
   fragment with identical list ID and geometry but different header between
   verified receipts. Verify no old grant follows the new screen. Try manual
   single scroll if re-review is required.
5. Use only test contacts and a synthetic outgoing-message draft. Review exact
   recipient/content and cancel. Verify no real sending, calling, deletion,
   posting, payment or settings change. No protected capture/password/OTP.
6. Stop during each phase: microphone, planning/provider, review, text field,
   navigation, post-action verification, loading/recovery, drawing generation.
   Test permission/notification removal and global microphone mute. On unmute,
   Buddy must remain idle until explicit tap; no automatic reacquisition.
   Test camera and Bluetooth/headphone interruptions.
7. Verified context/workflows: search A/B/C/B, recall previous distinct query,
   ambiguous ordinal, unidentified newer entity, corrected search, app
   transfer, expiry/private session. Learn a user-approved named route and
   Stop mid-replay; shortcut must survive. Repeat after layout change and
   verify fresh resolution and opt-in review; inspect/delete memory.
8. Scan & Explain: photo/PDF, Hindi/English, OCR review, crop/privacy, cancel
   during capture and upload, approved text-only inference, read-aloud.
9. Teaching: generate user-authored explanation, pause/seek at a word, save,
   reopen step/time/speed paused. Confirm narration synchronization, actual
   on-device TTS and lesson playback. Draw unseen objects, connected diagrams,
   move/resize/Undo/Redo, restore, PNG and SVG export and inspect files.
10. 3D: generate an original scene, rotate, extend one named rotated component,
    verify dimensions/pixels, Undo, save and restore; import unrelated GLB
    and verify hidden prior editable model cannot be exported/shared. Confirm
    ambiguous pronoun produces clarification, not arbitrary edit. Test GPU
    surfaces, background restoration and memory pressure on target hardware.
11. With explicitly authorized separate test credentials only: select the user
    provider, review exact prompt/screen data, verify rate limit/invalid key,
    cancel, no silent fallback. Confirm 18-attempt Sarvam speech allowance
    separate from text and no requests after exhausted activation. Do not use
    owner paid credentials in automated QA.

## Evidence meanings
Unit and JVM fixture tests use synthetic observations, model replies and
approvals. Android source compilation and direct invocation-path checks prove
compiled availability, not runtime delivery. CPU rendered/GLB evidence is
not physical Android GPU or device evidence. Only completed emulator runs or
actual phone tests may be called device verification. APK build and signature
checks do not establish that the full product works on real apps.
