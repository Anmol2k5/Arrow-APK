# Native semantic executor

`DeviceActionExecutor` accepts only the existing native review lease (via the service/controller),
one action and the reviewed observation. Every dispatch requires a new accessibility scan, exact app/window,
unobstructed target, matching screen, visible and enabled node, and the required Android action on that node.
Checks run again at the actual dispatch boundary. No delayed gesture, target fallback, generic global key or
second accessibility service exists in this executor.

- Reviewed semantic navigation taps, forward/back scrolling and search text entry route through this executor
  from the existing Assist review UI. Text entry sets only a currently empty public search control and does not
  overwrite user input. Protected fields, dialogs, windows and private targets are not supported.
- Explicit horizontal node-scroll capabilities and exact play/pause control taps are supported by the native
  dispatcher when the higher-level native observation and review surface expose them. This is not an API for
  synthesizing swipes or system-wide media control.
- Long/double press, coordinate input and visual tap, general form editing, replacing/clearing text,
  unclassified IME submit, arbitrary global navigation and synthetic gestures do **not** dispatch here.
  Intents and explicit OS handoffs use separate reviewed interfaces.
- Android accepting the call is **EXECUTED_UNVERIFIED**, never VERIFIED. Rejection or interruption after
  dispatch has an unknown effect and is never automatically retried. Postconditions use an independent
  observation, not the immediate API return value.
- `mobile/tests/DeviceActionExecutorContractTest.kt` checks the actual production dispatch gate using an
  instrumented, deterministic native callback; this is not a physical-device or third-party app test.
  Run from the checkout:
  `ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar" KOTLINC=kotlinc bash mobile/tests/run-device-executor-contract.sh`.

## Source research

Inspected [OpenPhoneUse at db3a107556b8fbf3dc346f7b54e5fce3e36dad07](https://github.com/joungminsung/OpenPhoneUse/tree/db3a107556b8fbf3dc346f7b54e5fce3e36dad07).
[LICENSE](https://github.com/joungminsung/OpenPhoneUse/blob/db3a107556b8fbf3dc346f7b54e5fce3e36dad07/LICENSE) is MIT, copyright 2026 joungminsung.
Paths relative to `app/src/main/java/com/phoneuse/`:

- `agent/DeviceController.kt`: separates the action contract from a later confirmation snapshot.
- `service/AccessibilityDeviceController.kt`: native click, editable-node action and directional semantic
  scrolling; handles fresh node resolution and platform-specific return values.
- `agent/ActionReceipt.kt`: a native acknowledgement may be reported as explicitly unverified.
- `agent/ConfirmPolicyGate.kt`: separate user-confirmation gate. Arrow does **not** import configurable
  skips for sending or changing state, coordinate input, focused-node fallbacks or clipboard injection.

Design reference only; no OpenPhoneUse code or assets are imported.
