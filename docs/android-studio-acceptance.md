# Android studio and phone-workflow acceptance

The starting revision is `27f03ecea6b146af12e9471ea98d7936e6f1be84`.
Preserve the 187 application, 30 relay and 27 packaging checks from that
revision, along with the existing native checks. The list below is an
acceptance checklist, not evidence that a capability passed.

| Area | Required behavior and honest verification |
| --- | --- |
| Android app interactions | Select a real Android destination. Verb, receiver and any data passed appear in a fresh one-use preview. Nothing dispatches before approval; an accepted operating-system handoff is not proof that the receiving app completed an action. No generic hidden input, broad screen read or credential actions. |
| Multi-step plans | Use a real configured provider through explicit review. Reject unrecognized operations and unsafe inputs. After a native handoff, pause until the user returns and acknowledges; stop cancels future steps and there is no unattended replay. Validate an offline local step separately. |
| Optional floating assistant | Standard and Nano do not request overlay permission. The optional profile can show a small system overlay after Android permission and an explicit start. Dismissal, app/process stop, permission revocation and session timeout take it down. It does not inspect the underlying display or capture input outside its bounds. Check exact manifest and user-facing controls on Android; follow OS suppression of protected windows. |
| Creative sketch | Review a prompt with its chosen model and endpoint. Accept only inert drawing data. Generate a sketch without a lesson/quiz, preview animation, then edit or discard locally. Stop on navigation, no fallback. |
| Voice and editing | Dictate a modification with the foreground, offline speech engine. Review the transcript or type instead; never apply a partial transcript. Check brush, eraser, undo and redo, and ensure switching to a new branch of edit history clears redo. |
| Storage and export | Save a named editable drawing, reopen after process restart and edit. Export both PNG and SVG via Android's explicitly chosen destination. Inspect PNG dimensions and compare equivalent SVG geometry; reject executable XML and external resources. |
| Graphs and diagrams | Plot an equation or formula from supported structured inputs; redraw after changes. Create benign physics, flowchart and circuit diagrams without arbitrary code, and include readable representations. Record formula and symbol coverage rather than claiming universal math. |
| Lessons | Save a generated lesson with no credentials or context attachments; restart offline, choose it, and replay drawing and narration when compatible offline Android TTS is present. Rename/delete and exercise a bad local record without losing unrelated lessons. |

Use controlled local test inputs and unprivileged apps. Do not use real private
messages, authentication, payments, purchases, externally visible posting,
or user data in automated tests. Keep replay and package verification distinct
from final handset behavior.
