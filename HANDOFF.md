# Arrow Android handoff

The integrated project represents the next revision of the existing Arrow APK.
Its previously verified parent is `68d3b7d628e4fea2294f1100a189703320e65fa6`.
New source identity must come from Git and the build report, not this file.

## Recreate the validation

1. Check out the exact commit in the artifact's `git-revision.txt`.
2. Use Node 24 and JDK 17 with the Android versions in
   `scripts/ci/setup-arrow-android.sh`. Keep the pinned lockfile.
3. Install with `cd mobile && npm ci --no-audit --no-fund`.
4. From the repository root run `bash scripts/ci/run-arrow-tests.sh <report-dir>`.
5. Verify both ARM64 profiles in **Build Arrow AI ARM64 test APK**.
   Run **Verify standalone Arrow on Android emulator** separately so an
   emulator infrastructure issue cannot masquerade as an ARM64 compile failure.
6. Record job outcomes, APK SHA-256, exact source identity and signing evidence.
   Match CI-run commit, artifact name and embedded contents before handoff.
7. For testing not covered by automation, follow the single
   [expanded Android acceptance checklist](docs/expanded-android-validation.md).

## Resume without a local checkout

Restore the newest authorized source checkpoint from persistent storage. Do not
replace it with the earlier standalone Lab APK or start a new project. Validate
the parent and tree, then check status; use the existing approved feature branch
only. Never force push or change the default branch, Releases or signing keys.

See [TASKS.md](TASKS.md), [test report](TEST_REPORT.md), [feature matrix](FEATURE_STATUS.md),
[known issues](KNOWN_ISSUES.md), [security review](docs/expanded-android-security.md),
and [third-party notices](THIRD_PARTY_NOTICES.md). Ordinary tests do not require a
physical phone, live provider credentials, or a connected Windows PC.
