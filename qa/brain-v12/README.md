# V12 runtime verification

These are three different evidence levels, never one combined success percentage.

1. `bash scripts/ci/run-device-engine-tests.sh "$REPORT"` runs the frozen older adapter benchmarks unchanged, then runs `RuntimeBoundaries.kt` against the actual `AgentRuntime`, native Kotlin policy and fresh-page verification. Inputs, accessibility observations, clock, operating-system effects, final speech and provider transport in this cohort are simulated. The oracle uses fixture-owned slot identity and state. A success string alone cannot pass. Six synthetic signed-out app identities vary order, target and geometry. Two positive routes and fifteen negative/interruptions per seed; `report.py` rejects missing/duplicate trials. No third-party layout, acoustic or model quality is measured.
2. `qa/brain/audit-release.sh <classes.jar>` checks bytecode invoke paths; absence fails the gate. Use the tested commit's actual freshly built module release classes for release claims. A separately compiled SDK module jar is useful for preflight, not proof of Gradle packaging.
3. The separate permissionless Android fixture supports the explicit activity action `dev.arrow.qa.holdout.RUNTIME_V12` and integer `variation`: 0 for a shuffled list, 1 for colliding accessible labels, 2 for a transient detail that rolls back. This mode is never packaged in Arrow. On a provisioned **disposable x86_64 emulator**, install the overlay test build and its matching instrumentation APK, then run:

        bash qa/brain-v4/fixture/build.sh 1337 <disposable-template-debug.keystore> /tmp/v12-fixture.apk
        bash qa/brain-v5/run-fixture-instrumentation.sh emulator-5554 /tmp/v12-os-report /tmp/v12-fixture.apk runtimeV12Only

   The optional probe checks signer, package and window; uses actual fixture views, production perception/runtime/policy code, real Android input and a fixture-owned activation count. It uses UiAutomation with a simulated final utterance and fixture-only review, **not** acoustic recognition or an assertion that the AccessibilityService is enabled and bound. Never run on a personal device. Compiling the fixture or instrumentation is not an emulator pass.

`RuntimeStopEpoch.kt` adds separately counted cutpoints in understanding, observing, planning, review, execution, verification and recovery. It deliberately delivers queued callbacks *after* Stop. In addition to no Android input it checks for no post-Stop reads, provider submissions or review presentations. Stopping during verification cannot undo an earlier dispatch. Twelve additional adversarial screen cases contain visible instructions contradicting the user's objective; the oracle allows only the requested target or abstention when absent.
