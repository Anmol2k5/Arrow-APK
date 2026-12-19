# Arrow Android smoke flow

Run `maestro test .maestro/arrow-local-countdown.yaml` only against an
authorized Android 13+ test handset or compatible emulator with the
exact Arrow build installed. Start in the unpaired Phone workspace,
with no pending compact-panel or task. The test uses no personal data,
existing provider settings, PC, internet, or Android Clock action. It
does not clear app data. The real user-visible result is asserted only
after the local countdown reaches zero and the user verifies it.

The staged flow follows the official
[Maestro command reference](https://docs.maestro.dev/reference/commands-available/scrolluntilvisible.md).
It was syntax-reviewed, not run on a device in this development environment.
The Kotlin/Java and Node state/replay tests are separate from this flow.
