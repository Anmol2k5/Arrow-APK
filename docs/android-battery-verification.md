# Manual Battery Saver verification

On a test Android device, open **This Phone → Chat → Manual task planner**.
Choose **Make a manual change → Battery Saver → Start this manual guide**.
Before making any change, press **Read Battery Saver before change**. The shown
status comes from Android's `PowerManager.isPowerSaveMode()`, not OCR, a provider
or an inference. Open Android Settings yourself, check the Battery Saver
control, and change it only if you want to. Return to Arrow, choose **I see the
relevant control**, and press **Read Battery Saver after my change**. Arrow shows
both observed states and distinguishes a changed state from an unchanged state.
Finish with **Yes**, **No**, or **Not sure**; the self-reported outcome and
observed OS states are shown as separate facts. An observed state difference
is not proof of who or what caused it.

This is an optional foreground-only local read, available to the manually
chosen Battery Saver change guide. There is no OEM screen capture, service,
new permission, setting write, upload, actuator, or provider authority.
No response from the device is treated as consent or completion. The prior
value lasts only within this task while the bounded session is active, and the
result is not persisted. Stop, timeout, replacement and pending read
interruption invalidate stale responses. If unavailable, use the existing
manual outcome flow instead. Manually test both unchanged and changed results,
and confirm that stopping a task clears the prior observations. Record the
device model, Android version and expected/actual states during the consolidated
device test; unit tests do not verify the Android device's actual state.
