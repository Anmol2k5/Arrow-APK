# Two separate calculator checks

Arrow's built-in calculator is not evidence that an external app works.

1. **Independent system calculator (optional emulator scenario).** On a clean synthetic Android emulator, `python3 scripts/ci/check-emulator-system-calculator.py` checks for a preinstalled system package (`com.android.calculator2` or `com.google.android.calculator`). It uses the actual Arrow user-selected, previewed launcher. Maestro, **not Arrow**, presses the external keypad and verifies the visible result 1000. No third-party APK is installed by this script. Exit 77 means not run, never a pass. An OEM calculator with different resource IDs requires a separate supported fixture for the driver. This check is not a claim that Arrow can autonomously control any calculator.
2. **Arrow Practice Calculator (synthetic cross-package task).** Optional separate test app `dev.arrow.practice.calculator` contains its own calculator UI and decimal evaluator. With the user’s explicit approval its visible keypad computes the single reviewed expression and returns the exact displayed expression and result to Arrow. Hand-off uses an explicit Activity and a process-local one-time ticket, matching packages/signers, expiry and no private data. The development signer is not proof of authorship. No generic instructions, signatures, accessibility, network, screenshot or text-input rights are granted to peers. Normal Arrow use never needs the fixture.

Build with the same **development** signer, never a production key:

```sh
ARROW_FIXTURE_KEYSTORE="$PWD/mobile/android/app/debug.keystore" scripts/test-calculator-fixture.sh /tmp/practice-calculator.apk
```

On a clean test emulator install the test APKs, then run `maestro test .maestro/arrow-independent-calculator.yaml`. This scenario is separate from the system calculator check. The fixture is never bundled in Arrow. Process restart, wrong nonce or missing/mismatched package cannot produce a verified result.
