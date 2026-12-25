# Local candidate build status

Overnight package already verified at old versionCode 17; it is not the Autonomy V2 APK. V2 bumps versionCode 18 but preserves `com.arrowcompanion.apk` and compatible prior test signer. SDK37/JDK17/NDK27.1/CMake3.30.5/Gradle9.4.1/Node24 caches retained; one controlled local assembly via `scripts/ci/build-local-overlay.sh`. Frozen Git source receipt, exact embedded Hermes bytes, all native ARM64 ELF segments, signer, manifest, CRC and SHA-256 are gated before artifact exposure. No CI or Windows. Build/test final results are in the separate checksummed final exact-checkpoint report, never asserted based on compilation or older builds.

Manual publication after user's review (only if new branch or compatible fast-forward; never force):

```sh
git push origin integration/arrow-autonomy-v2:refs/heads/integration/arrow-autonomy-v2
```
