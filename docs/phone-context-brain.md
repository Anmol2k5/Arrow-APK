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
