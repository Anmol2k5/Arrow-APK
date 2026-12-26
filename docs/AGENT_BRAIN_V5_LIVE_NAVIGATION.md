# Buddy navigation follow-ups

This change connects a Buddy conversation to native navigation in an existing, visible Assist session. It covers direct local destinations, references to verified local tabs, positions in a public tab group, locally parsed journeys, and reviewed single or ordered model suggestions. It does not turn on screen sharing or start a new Assist session.

## Behavior

- The on-device recognizer must have Keep talking enabled. The system speech provider remains single-turn. No private session uses the new path.
- A spoken local destination can go directly to planning inside the selected app. Each proposed tap or scroll still needs native approval. Model suggestions retain their preview and approval checks.
- For positional requests, Arrow requires a complete native TabWidget with a unique selection and eligible public labels. It uses physical left-to-right or top-to-bottom order. Next never wraps. Custom tab bars, unknown captions and unlabelled icons need separate work.
- Buddy releases the recognizer during navigation. It can listen again after final verified success, subject to the original six-turn or three-minute limit, a 90-second navigation limit, and audio and session checks. It does not listen for spoken interruption during execution. Use the visible cancellation controls.
- Cancellation, an unresolved goal, an expired review or a scope change ends this handoff. An input Android has already dispatched cannot be undone. There is no new persistent transcript, screenshot upload or credential path.

## Physical-device acceptance checks

1. Use an overlay build. Enable on-device speech and Buddy → Voice options → Keep talking. Start Buddy. In Phone Agent select an app with a native public tab strip. Choose Assist with approval, leave the step list empty, then Review discovery → Open app and inspect controls.
2. With a visible strip such as Books, Overview, Details and Books selected, tap Buddy once. Say “next tab”, review the actual target and approve. Confirm Overview becomes selected. Wait for the mic cue. Say “next tab”, then “previous tab” after the second result. Verify each request uses the new screen and there is no unsolicited back navigation.
3. On a supported screen ask for two public destinations in order. Test local speech and a reviewed model proposal separately. Verify Buddy waits until the last destination. Decline a review on another run and check that the next action and mic restart are suppressed.
4. Repeat with a changed foreground window, Stop, a headset disconnect, a locked phone and a changed selection before approval. Check for stale inputs and unintended microphone restarts. Test background audio and Camera contention separately.
5. Repeat with Keep talking off and the single-turn speech provider. Confirm no automatic microphone restart.

Host checks use synthetic screens, model responses and simulated user approvals. The release audit checks compiled invocation paths. Neither verifies Android event delivery, account access, live audio or microphone contention.
