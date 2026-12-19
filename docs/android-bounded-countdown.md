# Arrow's local countdown task

Manual task planner → **Start an Arrow countdown task** → Preview 10, 30, or
60 seconds → **Start countdown**. This is an in-Arrow countdown only: it does
not set an Android alarm, schedule work in the background, open Clock, write
to any Android setting, play an alarm, or call a model provider.

- **Pause** freezes the remaining time. Leaving the foreground also pauses
  an active countdown, or invalidates an unaccepted start/resume preview.
- To resume, select **Read remaining time**, review the fresh snapshot and
  select **Resume countdown**. A resume proposal expires after eight seconds,
  and cannot be reused. The whole task expires after two minutes from initial
  preview, including pauses; resuming cannot extend that deadline.
- Reaching zero shows a pending-check state. **Verify elapsed time** confirms
  the app's local monotonic countdown is actually at zero. It does not claim a
  third-party app or external task was checked.
- **Stop countdown** clears live timer data. Choosing a new countdown starts a
  new revision. The last eight purpose-built step labels are local to the
  current open view. No personal data, history, or approvals are persisted.

During the consolidated device pass, start a 10-second countdown; pause, wait,
refresh and resume before the preview expires; check that the remaining time
does not advance while paused; verify at zero. Try waiting more than eight
seconds on the resume preview and leaving Arrow before confirming. Stop and
start a fresh run. Check that switching tabs drops the local task and that
neither an OS timer nor an alarm was created.

Settings guides also offer explicit Pause and Resume. Resume returns to the
observation step with prior readings discarded; manually check the screen
again. A Battery Saver comparison after resumption must take a new baseline.
