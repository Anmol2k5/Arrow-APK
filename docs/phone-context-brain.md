# Voice follow-ups on Android

Start Buddy with verification enabled and Phone Agent connected on a supported Overlay build. Choose Keep talking for automatic follow-ups when available. Tap Buddy again if Android pauses recognition or media is playing.

## Try it

1. Say “Open YouTube”, then “Search Ronnie Gaming”. With the official YouTube app already in front, try the search on its own.
2. Say “Open his channel”, then “Play his latest video”. Alternatively, ask for the latest video directly after search. Review local screen access and each proposed tap. A verified channel can continue listening when Keep talking is enabled.
3. As a single request, try “YouTube kholo, Ronnie Gaming search karo, uska channel kholo aur uski latest video chalao”. The search is cancellable. Each navigation step still needs review.
4. From verified YouTube results try “Search the same on Spotify”. Check the words and destination before approving. The destination app may send those words to its own servers. A launch alone does not establish results.
5. In an active Phone Agent Assist discovery session with a selected model, complete two navigation goals, for example Library and Videos. Say “previous tab” or “wahi tab kholo”. Check the resolved goal before allowing it. Arrow requests new approvals and fresh observations for the selected destination.

## What is retained

Buddy keeps the user's verified YouTube query, stage and window ID locally for up to 60 seconds after search or channel verification. It clears this context on unrelated commands, session teardown and explicit cancellation. It does not persist the screen tree or transfer a saved tap. The existing conversation and shortcut mechanisms have separate lifetimes.

Reviewed navigation keeps the last two distinct verified public destination names for up to 90 seconds after a successful goal. These names belong to one active device session and planner grant. Changing either prevents reuse. Pause and Stop clear the names. No extra history is added to provider requests.

## Device checks still required

- Use at least two channel names, including one with multiple similar results. A missing or ambiguous result should stop before dispatch.
- Open a different channel manually before requesting playback. Check that the named channel cannot be substituted. On the correct channel, the next proposal should match the current Videos and Latest selections.
- Switch apps during countdown or cross-app review, lock the device, and press Stop during each stage. Verify that cancelled actions do not resume.
- Repeat with a hidden search field, visible keyboard, different locale, an ad and a video already playing. Unsupported layouts should leave the user in control.
- Check Android speech endpointing, overlay text truncation and TalkBack on a physical device.

## Integration notes

The change builds on main c580823. When combining the Voice Buddy branch, keep the new task routing after the final transcript and permission checks, before the generic multi-app parser. Preserve the session cleanup, BuddyTaskContextTest in the wake suite and BuddyPipelineTest in the native policy suite. The universal renderer and its build configuration are unchanged.

## Reviewed list navigation

In a selected app's Assist discovery session, try “Open Photos tab”, “Explore kholo” or “संगीत खोलो”. The planner can also propose Trending. The normal model selection and goal approval still apply.

If the tab is off screen, Arrow can offer one scroll in a single accessible list. At least two distinct, recognizable rows must be available as reference points. Their text stays local. Each proposed action goes through native review. A scroll is verified only when two rows move together in the requested direction. The planner reads the result again before selecting any revealed tab. Ambiguous lists, protected views, wrong-way movement and repeated scrolling are not accepted.

Arrow waits briefly for explicit loading indicators. It stops if loading persists, the app changes or the screen becomes unsafe. Changing direction, browsing long lists, choosing arbitrary controls and icon-only navigation remain manual.

## Finding an icon by voice

With Phone Agent in Discover for a selected app, ask Buddy “Where is the search icon?”, “search icon kahan hai?” or “सर्च आइकन कहाँ है?” A single accessible match can be marked immediately. If AI navigation asks for clarification on a Search or Photos goal, the panel can also offer a local lookup. This does not resume the plan or mark the goal complete.

On Android 14 and newer, a missing label and one to twelve eligible unnamed buttons can trigger an offer to read one app window. Inspect the window first. **Read this window once** permits a single local lookup using text recognition and icon templates. No image is saved or sent to the model. A visual hint cannot tap, type or become a planner action. Check the mark yourself and choose **Rescan**. Outside Discover, Buddy's standalone screen question stays limited to accessible controls.

For device testing, compare a labelled button, two identically labelled buttons and an unnamed search icon. Expect a mark, ambiguity and a consent prompt respectively. Cancel the prompt, switch apps during lookup and try Stop during lookup. Check that none of these cases produces a stale mark or a tap.

## Installed app handoff

With local verification and Keep Talking enabled, try “Notion app open karo” using an installed app with a unique launcher label. Review the displayed package before tapping. The exact title wins over removing a trailing “app” or “ऐप”. Duplicate candidates require clarification. A verified open can continue the existing voice session if the microphone is available and media is quiet. Try “Open YouTube” next.

Switching to an arbitrary launcher clears the previous search destination. After a YouTube search and a reviewed switch to another app, check that “search for football” does not silently target the old YouTube session. Stop during lookup and during verification should prevent any later listening turn. An accepted launch without foreground proof ends the attempt without an automatic retry.

The emulator calculator check records the native handoff status separately from foreground arrival. An accepted request alone cannot satisfy the arrival check.

## Linking searches in a spoken plan

Try “Search YouTube for jazz then search the same on Spotify” or “Search YouTube for jazz phir Spotify par bhi wahi search karo”. Only the immediately preceding explicit search supplies the words. The expanded plan requires a tap, including when prefixed with “run plan”. Arrow dispatches each next step only after confirming the prior one. A changed window can trigger a bounded recheck without resending the intent.

Maps and Spotify require a stable foreground window and matching search field and result row on two reads. Their local checker issues a single success for this evidence. After a spoken plan finishes, Keep Talking can resume. For up to 60 seconds a verified final YouTube, Spotify or Maps query can be reused by saying “Search it on Maps” with a fresh review while the source window is still in front. Chrome results, a launch alone and externally proposed plans supply no such query. No background microphone restart is added.

### Reviewed direct and recovered destinations

When an approved Discover goal exactly matches one unique public tab or Search control on the current screen, Arrow prepares that step locally without sending that frame to the model. The same fresh target check, native action review, and independent outcome check still apply. An indirect route such as Menu → Videos can ask the selected planner about Menu, then resolve Videos locally. If a tap might already have run, Arrow stops instead of issuing another tap. A known pre-dispatch stale choice can be re-observed once at the same layout, with a new decision and review. If the person reached the target in the meantime, two matching native observations can prove the destination without claiming Arrow tapped it.

Previous/same tab references require the verified window as well as the same selected-app session and model grant. A missing or changed foreground window discards the reference. These features are tested with production native coordinator, policy and verifier code against fixtures; they are not evidence that arbitrary third-party screens work.

### Teach a public navigation sequence

In Phone Agent, pick a supported installed app and enable **Learn verified sequences in this app**. Existing enrollments still exclude all taps. Tap **Also learn these eight public tab names** only if you want verified taps on Videos, Library, Photos, Albums, Music, Explore, Trending or Downloads included in that app's shortcut patterns. Other taps, result titles, contact names, queries, coordinates and private screen contents are never stored. A sequence must have 2–6 steps, a maximum of one fresh Search entry, and a verified completion. Prefilled/manual or failed steps do not establish a demonstration.

Name a saved sequence with a local two-word nickname such as *Morning Research*. Fresh partial matches, names already assigned to another sequence, and arbitrary personal text are not accepted. Drafting an existing sequence resolves its labels again from current UI and requires your approval. A public-tab sequence cannot be switched to Auto mode. Removing public-tab learning forgets these sequences and invalidates in-progress recording grants; disabling the original app enrollment forgets all its sequences. The same package/version/install identity and 30-day expiry still apply. The nickname is local to the corresponding route, not a global spoken shortcut.

### Correct an unstarted Phone Agent plan

After drafting steps, tap **Revise these steps**. “Actually search for jazz instead” changes only a unique earlier search; “step 2 ko badalkar upar scroll karo” changes that specific step. You can insert validated steps before or after an existing step, remove one, or cancel. Ambiguous, empty, duplicate, or sensitive changes are rejected as a whole. The preview stays local, expires after 30 seconds, is single-use, and is invalidated by blur or a changed draft. Applying it returns to Guide for a fresh plan review. It cannot modify a running Android task or reverse an action.

### Cancel and replace a goal before any phone action

While a reviewed discovery goal is still waiting for its first model choice, use **Replace goal before its first review**, or say “Replace the current goal with Albums” (“इस लक्ष्य को बदलकर फ़ोटो खोलो”). The old goal stops before a device action. Its cancellation cannot recall an already submitted model request. The new panel names the old goal, replacement, selected application, provider and model. It waits for fresh consent before creating a new planner. **Cancel** abandons that replacement; it does not resume the old goal.

A replacement is unavailable once the first action is proposed, including during approval, execution or verification, and after any earlier attempted step. It cannot cross an app, window, model registration or session, or consume a stale approval. The ordinary emergency **Stop** still works in every phase. This is not an edit-in-place of a running external task; completed phone actions are never described as undone.

The native review panel and selected-app status distinguish proposals, human approvals, Android-reported dispatches, and independently verified outcomes. For example, `2 proposed · 2 approved · 2 dispatched · 1 verified` means one dispatched step still has no verified success. The expanded system Island, when its display is available, exposes the same counts without showing app names, labels, queries or arguments. A recovered pre-dispatch failure is reported separately as a bounded retry; it never adds a successful action. Stop clears this live telemetry.
