# Device Engine tests
- Baseline app TypeScript and 327 app tests passed; 36 packaging tests and 30 relay tests passed; existing native JVM, wake synthetic and guide regressions executed. Local full script and additional combined native checks are tracked separately.
- New device-engine regression gate: scripts/ci/run-device-engine-tests.sh with public Android SDK jar, pinned Kotlin 2.2, production sources. Tests exercise real projection, dispatch policy contract, verifier, launcher matching, cancellation, geometry and privacy. This is JVM/test-fixture evidence, not an actual phone.
- Native Java instrumentation source compiled against Android API 35. AVD instrumentation will run real synthetic catalog observation/stale approval/dispatch and independently installed practice-calculator launcher/visible native confirmation. Real vendor apps and physical mic are excluded from automated acceptance.
- Build workflows now include feature/device-engine as well as the unchanged integration branch. Overlay/Base/Nano packaging, Base/Overlay emulator profiles retain existing gates. Release workflow not changed.
- Physical acceptance (Android 13+ Overlay; visual one-shot needs Android 14+): opt in to Accessibility and display-over-apps via user Android UI, open the native Assist discovery scope, check exact labels, approve a public search, verify after screen; test cancel/Stop before and after action, rotation, duplicate targets and private dialogs. Independently test contact-picker cancel and native dialer/draft preparation without actual send/call, then local visual guidance and safe refusal of protected windows.

## Measured local results
Original full regression command on the integrated checkout completed with exit 0: TypeScript,
327 app cases, 36 packaging cases, 30 relay cases, all existing native JVM harnesses, 4/4 held-out
synthetic wake positives and 19/19 negatives rejected, icon corpus and rendered RN component fixtures.
The combined Device Engine host gate completed with 38 perception checks, 40 reviewed dispatch
cases, real matcher validation, 91 verification assertion groups, 151 safety assertions and
production projection approval integration, and visual geometry/privacy. Each count is assertions
or test cases in its own harness, not separate physical workflows. The later scoped Back change
adds seven dispatch cases to this gate.
Android API 35 Kotlin native preflight compiled integrated Kotlin service, engine and catalog fixture
with production Java source signatures. Separate Java instrumentation compilation succeeded.
Overlay Expo prebuild/autolink completed without lockfile changes.
Full release Gradle/Android emulator must run on the feature branch GitHub CI before any APK claims.
Final grouped local Device Engine gate after Back/IME update: exit 0. 38 perception checks,
47 dispatch-gate checks, app matcher/dial validation, 91 verifier assertion groups, 151 safety
assertions, production scope/projection integration, and fresh-scope visual privacy/geometry passed.
