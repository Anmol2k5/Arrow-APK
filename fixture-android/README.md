# Cooperative fixture: external Android test app

This is a test harness, not a dependency of Arrow, accessibility service, external
calculator or remote-control tool. The released Arrow APK works without installing
it. If absent, Arrow reports that the fixture is missing rather than opening a
different app. Never collect or send a user's real messages, passwords or screenshots.

1. Build Arrow from the matching checkpoint using its existing Expo development signer.
2. With JDK 17+, Android platform 36/37, SDK Build Tools 37 and zip available, run
   `bash fixture-android/build.sh mobile/android/app/debug.keystore /tmp/Arrow-Cooperative-Fixture.apk`.
   It uses only the **development** signing convention. Do not pass a production key.
3. Install both apps on the test emulator. In Arrow open the cooperative fixture
   guide or agent entry, review the destination, then tap **Open test fixture**.
   Android resolves only the explicit activity in `com.arrowcompanion.fixture`;
   both apps check package and matching signature. Launching the fixture directly
   does nothing. Arrow's test signer is public, not a private authorization boundary.
4. **Guide:** tap **Find target**, then tap the highlighted row yourself. Repeat
   on the next screen or tap **Finish guide** after a current highlight. User
   navigation is checked against the real destination but never counted as an
   Arrow action. The highlighted candidate must still be current. **Agent:** tap **Find target**,
   read the named synthetic action, then **Confirm one tap**. After a fresh
   pre-draw confirms the visible destination, repeat for the second screen. Tap
   **Return result**. A result is never inferred from just opening an app.
5. Negative scenarios: **Change layout** invalidates approval; **Stop session**,
   focus loss before a pending confirm, backgrounding, recreation, timeout,
   wrong signer, wrong caller, ambiguous geometry and stale results fail closed.
   No approval survives restart. Selections expire after 15s, fixture session
   after 120s. Guide never reports an executed action. Partial executions are
   not advertised as completed.

The fixture owns its dynamic UI, uses different synthetic labels and row order
on each render, and observes only locally constructed public visible buttons. A
password-type synthetic test widget is deliberately **never** observed. Confirm
checks the full fresh frame (dimensions, rotation, generation, roles/slots, labels
and bounds), performs only the approved owned button click and reads the actually
visible destination. The only results sent across apps are nonce, bounded enum
and verified step count. Neither side has network, storage or screen access as a
result of this handoff. The fixture declares no permissions.

Run `bash fixture-android/test.sh` for deterministic JVM checks independent of the
Android SDK. Physical/emulator interaction is a separate test; a passing compile
and a mock must not be recorded as successful device interaction. A cooperating
app tests cross-package handoff but is not generic inspection, independent external
calculator verification, a cross-app overlay or unrestricted Android automation.

### Catalog practice

During an Agent session, open **Review catalog search**. The separate app offers a synthetic catalog entry followed by an independent scroll approval. It checks the text and the live row bounds after each action. Close the catalog to resume the two-step test. This practice never counts toward the navigation receipt and cannot enter text or scroll in other apps.
