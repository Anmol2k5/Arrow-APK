# Buddy navigation on Android

This development branch adds a navigation path for explicit spoken destinations. It uses the current app's Android accessibility tree. Search drafts, typing, media, contact requests and drawing still use their existing handlers.

## Try it on a phone

Use an overlay build on Android 13 or later. Enable Phone Agent verification, select on-device speech and leave private mode off. Open a non-system app with ordinary labelled controls. Use a test account without sensitive information. Substitute the labels and app names you actually see.

| Say | Check |
| --- | --- |
| “Go to Collections” | Check the package and goal on Buddy. A verified native tab can be selected after the initial review. Ordinary buttons require a separate tap. |
| “Orbit tab kholo” | An ordinary button named Orbit must not substitute for a tab. |
| “Tap Collections then tap Landscapes” | Each new control must come from the current screen. Look for a stable heading or selected state after the last action. |
| “Open Atlas then go to Collections then open Lantern then select Discover” | After the initial app list review, check each app's review. The second app must stay closed if verification of the first goal fails. |
| “Use AI to navigate to Exhibitions” | Enable an account or API planner first. The provider can choose intermediate routes. Non-public control names require a separate disclosure review. A direct match needs no inference. |

Tap Stop while the model is thinking, during approval and after the first action. Check that there is no later input or launch. An already dispatched action cannot be undone. Repeat with an ambiguous label, a changed app, a locked device and a changed screen during approval.

On Android 14 or later a missing label with unlabelled buttons can prompt a single local screenshot review. Check that rejecting the review sends no input. If a position is suggested, inspect the control and tap manually. Arrow checks for the requested destination before continuing.

## Scope

One app leg permits up to ten actions, eighteen planning turns, three model requests and 75 seconds. A journey can name up to three distinct installed apps. A window transition, unsupported surface, uncertain action or lost permission can end a run. Screen recognition depends on the metadata each app supplies. The runtime does not pass app contents between legs.

Run `bash scripts/ci/run-device-engine-tests.sh /tmp/arrow-v8` for host checks. The runtime cases in `mobile/tests/AgentRuntimeTest.kt` use synthetic pages, an injected clock and simulated approvals and provider replies. The older navigation benchmark uses a different adapter. Neither measures third-party app success on a physical phone.
