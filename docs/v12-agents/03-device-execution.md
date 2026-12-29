# V12 native execution and recovery

## What changed on the device path

Buddy's reviewed search still enters `PhoneAgentService.RuntimeOffer` and `AppSearch`; it is not a new generic executor. When a user authorizes a search:

1. The service opens an expiring, read-epoch/Stop-bound focus lease for the exact selected application/window. While awaiting review it polls window IDs/types every 200 ms at most for 40 seconds. An observed ownership change permanently ends that leg, even if the target comes back. It does not subscribe to all applications or read another app's text. This is not proof that an extremely brief unobserved switch never happened.
2. Each confirmed action revalidates the native grant and target. A loading state cannot start or consume a mutating review. After a visible native loading announcement clears, the editor waits for at least 250 ms of quiet before continuing. A loader does not count as a failed button lookup or authorize a second submission. Session and observation budgets still apply.
3. A local result requires the **exact** current native editor value, an accessible indexed row below the editor, and a safe matching title in it. A list must either identify itself as a results collection, or be the sole visible candidate directly following its static native results heading under the same parent. A generic list, substring elsewhere, suggestion, loose label, or list under some other heading is not evidence.
4. Two independent samples must agree on the exact matched row path, ordinal, geometry and a process-salted, unexported digest of the matched title. A list cell recycling into another title containing the same query resets the witness. The digest and screen labels are not persisted or returned to the caller. Result visibility is **not** playback or successful opening.
5. An exact, noninteractive empty-results heading beside the user-owned field can end the leg after two matching samples without submitting again. If there is a competing list, a suggestion, a different query, an IME or a dialog, that negative report is withheld. Buddy reports locally classified failures, not text from the application or model.
6. Existing supported native reviews, strict package/window checks, two-sample postconditions, no unrestricted gestures, and manual handling for sensitive operations remain unchanged. Native node lookup and observed postconditions are separate from model nominations.

## Verification

- Focused production JVM tests: result/heading structure, row identity change, foreign controls, alternate windows, stale callbacks, loading/quiet settling, repeated observations and Stop. The original scoped artist/album/place and multilingual tests remain in place.
- Android Device Engine host suite: passed. The frozen synthetic navigation benchmark remained at 48/54, no wrong-target actions or false completions; separate multilingual follow-up cohort 36/36, 33/33 safety, no stale rearms. Not physical-device evidence.
- SDK37 target compilation of changed execution sources passed. Final integrated release/build lifecycle is verified separately by integration QA.

## Physical tests still required

On Android 14 with Buddy visible, run a non-sensitive search with a native IME. Leave and return while the review card is pending. Check that approval cannot resume an invalidated grant; try Stop while waiting. In a controlled app, compare a loading list, a recycled row whose title changes but still shares the query, a stable indexed result, and an unrelated suggestions list. Verify actual window event ordering and that the target is not obscured by the overlay. Never send a real message or place a call as part of these tests.

## Reference review

Freedive `cb670de` (MIT) uses guarded gesture targets and dispatch lifecycle callbacks. TryWani `8699544` (MIT) includes semantic scroll and fallback swipes. Mobilerun Portal `180b77e` (AGPL-3.0-or-later) serializes rich accessibility tree data. Arrow did not copy their code; it retains narrow observation and does not treat dispatch as independent proof. No reference APK, shell, server or remote code was added.
