# V4 architecture (working integration, not a completion claim)

V4 retains the native V3 authority. A model may propose bounded outcomes/eligible choices, never permissions or direct Android commands.

```text
WakeBuddy final speech turn / explicit foreground request
  -> scoped intent and context
  -> selected public observation (local, privacy filtered)
  -> strict eligible plan / offline reviewed path
  -> fresh native validation and explicit action review
  -> Device Engine native executor
  -> independently observed result
  -> verified partial progress / scoped receipt
  -> next fresh reviewed step or completion / clarification
```

The provider and creative branches do not own cross-app actions. A separate reviewed skill suggestion may open a first-party workspace, and that owner must still validate the actual document operation. Existing Stop and epoch invalidation remain authoritative; no proposal or observed screen text grants consent. Speech-only WebRTC remains a separate microphone-owning foreground activity; route change, focus loss, stop or permission revoke retire the session. Streaming voice tools are not claimed.

Current memory checkpoint stores typed verified entity references and redacted task receipt counts within opt-in TTL and Stop scope. Historical evidence is not executable screen identity. Each cross-app reuse requires original source evidence and exact recipient-app/query review. No unrestricted private screen archive.

The current six-agent integration is still underway. Actual exact tool inventory and new tests will be recorded at the integration gate.

## Reference review and applied design

- [AndroidWorld](https://github.com/google-research/android_world), Apache 2.0: randomized controlled fixtures with independent durable outcome predicates inspire the V4 held-out suite. Its emulator-based benchmark is not executed here; V4 host results are not comparable leaderboard scores.
- [Mobilerun framework](https://github.com/droidrun/mobilerun), MIT, redirects the old droidrun repository; its Python/cloud-phone orchestration is not transplanted into the Android application. The separately licensed Portal is already reviewed in V3. Reuse the architectural division between observations and well-scoped tools, independently.
- [UI-TARS](https://github.com/bytedance/UI-TARS-desktop), Apache 2.0, offers multimodal desktop grounding; no desktop input backend imported. V4 semantic grounding abstains when target evidence is weak, and optional external image processing requires separate authorization.
- [Microsoft UFO](https://github.com/microsoft/UFO), MIT, separates higher-level orchestration from device agents, but Windows/multi-device dependencies are inappropriate for Arrow's local phone runtime. Keep one native execution authority and typed tool results.
- Requested android-control repository URL could not be opened in this lookup. No claims of direct reuse.
- Existing approved V3 reference notes and the prior a13n-go audit remain intact. No third-party code or assets copied by this coordinator.

The general design is constrained by the [Google Play Accessibility API policy](https://support.google.com/googleplay/android-developer/answer/10964491): native reviewed Assist and Guide preserve user control; do not equate an open-ended model proposal with permission for unrestricted phone automation.
