# Integrated candidate validation

| Check | Result |
| --- | --- |
| Original archive | ZIP validated; exact recovered tree `14558c5fa8e827ed3ddff4c6f7cc6c91c01b25fa`. |
| Frozen npm install | Passed with Node 24 and the unchanged package lock. |
| TypeScript | Passed. |
| App tests | **50 passed**, including all 42 original tests, 4 chat presentation tests and 4 calculator tests. |
| Relay tests | **20 passed**, all original mocked provider contract and relay tests. No paid credentials used. |
| Native JVM Guide suites | GuideCore (100,000 randomized crops), OCR session, GuideProgress and SavedGuideRecipes passed. |
| Native JVM policies | Kotlin fixture and Bluetooth observation suites passed. |
| Java Guide → local relay | Loopback TLS/mock test passed: exact image, bearer auth, parsed region and redirects rejected. |
| Expo release preparation | Android prebuild, all three Arrow native module discoveries, app ID/versionCode and Android Hermes release export passed. |
| GitHub workflow | actionlint passed. Host JVM checks above used the available Java 21 runtime and Java/Kotlin 17 compilation targets; CI is configured to use JDK 17. |
| APK and device | No updated APK, hosted Gradle build, signature verification, physical Android test or live provider result at this checkpoint. |

CI script: `bash scripts/ci/run-arrow-tests.sh <report-directory>` after `npm ci` in `mobile`. See [build setup](RESUME.md) and [manual validation](docs/consolidated-android-validation.md).
