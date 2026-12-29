# Buddy navigation on Android — V9

This development branch adds a navigation path for explicit spoken destinations. It uses the current app's Android accessibility tree. A local search can lead to an exact result and additional navigation. A draft ends the sequence after text verification. Media, contact requests and drawing retain their own handlers.

## Try it on a phone

Use an overlay build on Android 13 or later. Enable Phone Agent verification, select on-device speech and leave private mode off. Open a non-system app with ordinary labelled controls. Use a test account without sensitive information. Substitute the labels and app names you actually see.

| Say | Check |
| --- | --- |
| “Go to Collections” | Check the package and goal on Buddy. A verified native tab can be selected after the initial review. Ordinary buttons require a separate tap. |
| “Search Ronnie Gaming” | Switch apps after a previous search. Check the new foreground destination, including with the keyboard visible. |
| “Go to Collections then search for Blue Lake” | Check the tab first. Review opening Search, filling an empty field and submitting when needed. Edit the text manually before approval and verify that Arrow stops. |
| “Type Blue Lake in the search box” | Verify the text twice. Arrow must leave the draft without submitting. The app may update results as you type. |
| “Orbit tab kholo” | An ordinary button named Orbit must not substitute for a tab. |
| “Tap Collections then tap Landscapes” | Each new control must come from the current screen. Look for a stable heading or selected state after the last action. |
| “Open Atlas then go to Collections then open Lantern then select Discover” | After the initial app list review, check each app's review. The second app must stay closed if verification of the first goal fails. |
| “Go to Exhibitions” | With a planner connected, check the recipient in the initial review. A direct match needs no model call. A detour may use the planner. |
| “Mujhe Observing logs par jao” | Check that Buddy retains the full two-word destination. |
| “I want to see my saved exhibits” | On a screen with a menu leading to Collections, verify the nominated button before tapping the review. Buddy should report the actual verified destination. |
| “Search Blue Lake then open the matching result then select Photos” | Use a native, indexed results list. Only the exact title is eligible. The Photos step requires a verified Blue Lake detail heading. |
| “Open the matching result” | Start on an existing results page. Change the query while the review is visible. The old result must stay unopened. |
| “Open Atlas then search Blue Lake then open matching result then open Lantern then select Discover” | Failure to verify the detail page must prevent the second launch. |

Tap Stop while the model is thinking, during approval and after the first action. Check that there is no later input or launch. An already dispatched action cannot be undone. Repeat with an ambiguous label, a changed app, a locked device and a changed screen during approval.

On Android 14 or later a missing label with unlabelled buttons can prompt a single local screenshot review. Check that rejecting the review sends no input. If a position is suggested, inspect the control and tap manually. Arrow checks for the requested destination before continuing.

## Planning and recovery

An enabled account or API selection is offered for ordinary navigation. “Use AI to” still requires a configured planner. The initial card identifies the provider and limit. Private labels outside the public vocabulary need a separate one-use review. The provider receives proposed choices and a short action history. It cannot supply a gesture or claim success. Search and result requests run locally. The destination app can use its own network connection.

Check the following cases on a test account.

- Leave a menu unchanged after a tap. After polling, Buddy can try a different visible route. It must never retry the same failed action on that layout.
- Simulate a temporary provider outage with public options. At most one recovery attempt can use the configured recovery model. A refusal, invalid index or rejected consent ends the attempt.
- With destination memory enabled, revisit the same public destination from the same screen within a minute. A verified menu choice can save one inference. It still needs tap approval. Changing the window or disabling memory invalidates reuse.
- Test a label-free navigation button with an app-owned ID such as nav_orbit. Its ID must match the requested destination, remain unique and pass another native check before dispatch. Test a foreign ID, duplicate or changed control. None should receive input.

## Search behavior

An explicit app takes priority. Buddy can use an existing app shortcut or a reviewed Android search intent. When neither applies, the local editor works from a visible, labelled native Search control. It can submit via a unique adjacent Search button or a focused, app-owned single-line search field exposing the Android IME action. The keyboard action requires a one-use receipt for the verified query and its window. It grants no permission to replace or clear text in an unfamiliar app.

The editor checks for a matching result row on two stable observations with the keyboard closed. Text alone cannot complete a search or advance to another app. A draft ends after text verification. Custom controls, changed windows, hidden metadata and suggestion-only lists can leave a search unverified. Search text stays out of the AI navigation planner. Opening a result additionally requires a single accessible matching target in the indexed row, a fresh review and two stable observations of a matching detail heading outside the list.

## Scope

One app leg permits up to ten actions, eighteen planning turns, three model requests and 75 seconds. A journey can name up to three distinct installed apps. A window transition, unsupported surface, uncertain action or lost permission can end a run. Screen recognition depends on the metadata each app supplies. The runtime does not pass app contents between legs. The general editor excludes system apps. Existing app shortcuts, dedicated media workflows and selected-app Assist remain separate paths. Image-only controls with no usable native evidence still require manual interaction.

Run `bash scripts/ci/run-device-engine-tests.sh /tmp/arrow-v8` for host checks. The runtime cases in `mobile/tests/AgentRuntimeTest.kt` use synthetic pages, an injected clock and simulated approvals and provider replies. The older navigation benchmark uses a different adapter. Neither measures third-party app success on a physical phone.
