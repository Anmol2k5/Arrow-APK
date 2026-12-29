# V4 callable routes (current integration checkpoint)

The previous [V3 tool registry](AGENT_BRAIN_V3_TOOL_REGISTRY.md) remains the authority for existing conditional native handlers and their evidence. Counts here are actual production handlers, not a count of enum cases or app catalogue aliases.

## Buddy first-party review routes

| ID | Actual owner / purpose | Evidence boundary |
|---|---|---|
| organizer.draft | Existing organizer review | Draft, not saved reminder or fired notification |
| organizer.find-note | Opted-in local note lookup | Scoped read only; never remote skill nomination |
| scene.reopen | Existing local project owner | Revision/foreground proof, not a GPU render merely by opening |
| scene.create-or-teach | Existing 3D workspace | Review, renderer presentation and actual save remain separate |
| drawing.review | Existing editable sketch | Review, not a file or provider request |
| teaching.excerpt | User-selected/timed subtitle | Supplied cue evidence only; no playing-video capture |
| teaching.review | Existing lesson/Whiteboard | Reviewed lesson draft, not unverified live teaching |
| skill.match (new) | Editable local chooser; optional selected relay or explicitly eligible ChatGPT model | Strict nomination of an available existing skill, exact user subject, one-use review; another tool review required |

Eight directly routed review entry IDs including the new chooser; seven are the original specific handlers. The chooser is not eight new creative tools.

The generic native planner still emits four V3 tool values (TAP, FORWARD, BACKWARD, OPEN nomination). V4 allows the scoped selected-account nomination to propose an ordered list of up to four distinct observed public destinations. Structural members need actual native tab relationships, unique redacted labels, exact selection context and fresh review; the model cannot generate a native action or element ID. This is a more flexible contract, not four additional executable verbs.

Reviewed native paths also have independently evidence-gated scoped scroll/pane choice, search-keyboard dismissal, existing app launch/media/search and navigation, and on-device named structural tab review. Presence in the protocol enum does not establish availability. Action status and verification remain separate. Count any further completed routes after merging all workstreams.
