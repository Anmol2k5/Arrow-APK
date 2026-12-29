# Mode A on Android 14

The ARM64 Overlay build defaults to Mode A. Stop Buddy and use **Voice options →
Mode A** to change it. Off selects V12 navigation. Start Buddy again after changing modes.
For AI planning, configure your provider in Arrow. Check the requested
app and action before approving. Stop ends the active task.
Mode A interprets final text locally. A selected Android speech provider may
transcribe online. Apps receive their own search queries.

## Test one action at a time

1. Enable microphone, notifications and overlay access. Start Buddy from
   visible Arrow. Tap the face and wait for Speak now before each command.
2. Say “Open Chrome”. Within 60 seconds say “Search Italian restaurants near
   me”. Check the destination on the review card if prompted. With launch
   verification enabled a changed foreground app cancels the contextual search.
   A search launch does not prove that a particular business is visible.
3. For screen actions enable Arrow Phone Agent accessibility. Choose one
   supported app for reviewed discovery in Assist and bring it to the front.
   Try “Tap Reviews” when a single accessible Reviews control is visible.
   Check the highlighted target and approve once. Web content, custom views,
   duplicate labels and protected screens can be unavailable.
4. Try “Scroll down”, “Scroll up”, “Go back” and “Go home” separately.
   Confirm each native review. Home requests the launcher without claiming
   destination verification. Switching apps may end the selected app session.
5. Try “Open the third result” in a list exposing accessible indexed results
   starting at the first row. Missing, overlapping or ambiguous rows must
   fail. Arrow never guesses coordinates.
6. Focus one empty approved Search field. Say “Type Italian restaurants”.
   Inspect the exact text. Cancel once, repeat and approve. Submission is
   separate. In Maps or Spotify say “Submit search” within 30 seconds of
   verified typing and approve the matching field. Private fields, arbitrary
   chat dictation and sending are outside Mode A.
7. Say “Cancel” during a new listening turn while the manual review is open.
   Confirm no action was sent. Use the visible Stop control at any time.
   Repeat with a rotated screen or a different app before approval. Verify
   no stale dispatch. Stop cannot undo a dispatched action.

These are physical acceptance steps. Host tests exercise parsing, destination
expiry, screen policy, session ownership and the simulated mode switch.
