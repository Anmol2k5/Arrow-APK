# V3 verification log and release procedure

## Independent baseline

Clean equivalent V2 merge 65e085372a715b83c4ff7dc8289f9a0baedbf05b was tested independently by Agent 6. TypeScript, 463 application tests, 94 packaging checks, 30 relay tests (587 named), native Device Engine and wake suites, host geometry/CPU, and mounted UI fixtures exited 0. Counts are baseline, not V3.

## Integrated checkpoint evidence so far

- Intermediate V3 47441bc: TypeScript and 475 application tests pass. Independent Android SDK37 portable mixed compile of wave-two source succeeded: 841 classes; actual Expo compile jar and standalone perception factory; not a Gradle release claim.
- Coordinator's actual mounted Buddy, skill/goal composer, organizer, learned route repair, Island, scene voice, sketch and teaching checks passed on integrated source (native/relay mocks). One stale prior Stop message expectation was found by independent full-run QA and updated to the truthful new copy, retaining/strengthening actual model and callback assertions.
- All six specialist reports contain focused native/JS/mounted tests, exact local checkpoint, actual fixture scope and limits. Latest production change must pass the final whole-source suite, not just a specialist test. Final counts and APK receipts will be attached in a separate exact-SHA delivery report.
- Actual controlled host cancellation micro-benchmark: 5,000 measured iterations, five synchronous local participants, all 5,000 stale local receipt checks refused. This excludes Android binder/native dispatch, ASR and OS timing. Agent1/3/5 controlled local classifier/goal timings are also scoped to host only.
- Android instrumentation fixture sources use synthetic apps and content, never real personal apps. Compilation and signing can be verified without runtime; current cloud lacks AVD/emulator and KVM. No emulator/device claim.

## Reproduction

From a clean exact commit in the cloud with existing authorized Android SDK37, JDK17, NDK27.1, CMake3.30.5, Gradle9.4.1, Node24, frozen npm dependencies and existing pinned test tools:

    bash scripts/ci/run-arrow-tests.sh /path/to/new-report
    bash scripts/ci/run-device-engine-tests.sh /path/to/new-report
    bash qa/wake/test-invariants.sh
    node qa/brain/cancellation-timing.mjs
    bash scripts/ci/build-local-overlay.sh --check
    ARROW_GRADLE_OFFLINE=1 bash scripts/ci/build-local-overlay.sh FULL_COMMIT_SHA /path/to/new-package-output

The broad suite already invokes the native geometry suite, wake suite and mounted components. The new release-bytecode gate inspects exact pre-R8 native classes from the built release; it verifies linked method paths, not actual phone dispatch. The packager refuses a candidate before matching exact source commit/tree, release JavaScript Hermes bundle, ARM64 ELF loadability, manifest and permission gates, pinned test signing identity, zip alignment and integrity.

A final delivery is distinct from this tracked source document so the exact source commit stamped into the APK does not change after testing. The report and evidence must identify the exact commit/tree, actual named test counts/exit code, package variant, APK checksum and signer; explicitly record any failed or unexecuted test. Never substitute V2, package alone or static check for on-device proof.

### Continuation version 20 validation

Previous exact a9a096d delivery: 477 app, 94 packaging and 30 relay named
checks (601), actual signed ARM64 release. Continuation adds mounted App
manual navigation handoff fixture, exact note lookup and provider framing
fixtures, contextual review fence and typed outcome fixtures, actual native
owned Search submit, and extra compiled call predicates. Specialist focused
checks passed; DeviceOwnedSearch alone reached 123 assertions before merge.
Full host, native, APK and provenance verification for the frozen version
20 candidate are intentionally reported separately against its exact SHA.
No Android emulator/physical execution or live model-account claim.
