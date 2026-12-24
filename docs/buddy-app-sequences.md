# Buddy app sequences · Android 13+ Overlay

Enable Phone Agent in Accessibility. In Arrow open **Voice options** and turn on **Verify launches and searches locally** before starting Buddy. Start Buddy, tap its face and wait for speech readiness. Say “Run plan” before a local sequence to start after a visible five-second delay. Tap to cancel. Without that phrase, tap the plan caption to approve. AI proposals always require approval. Stop ends the session.

Try these local commands with the relevant applications installed.

- Open Chrome then open Maps
- Chrome kholo phir Maps par Delhi search karo
- Search YouTube for jazz then search Spotify for jazz

For a model draft, configure the optional AI relay in **Voice**. Open **Plan across apps**, tap **Speak goal**, say a public goal naming the apps in English and tap **Create AI plan**. The relay receives the goal and planning instructions. Review the returned steps, choose **Review on Buddy**, then check the floating preview. No screen content goes to the model. Voice sequences use local parsing, not the AI relay.

Each plan has two or three different apps selected from YouTube, Maps, Chrome and Spotify. A query can be up to 38 characters. Android must resolve each app before approval and again at launch. Launch verification means a stable matching foreground window. YouTube search requires a matching query and visible result evidence. Maps and Spotify check matching search fields and result lists locally on two consecutive observations. Chrome searches can only end a plan and report that results need checking. App versions, verified links, keyboards or sign-in dialogs can prevent verification.

If a window changes or verification stalls, Buddy asks you to return to the expected app and checks again within a 12-second step limit. No automatic repeat dispatch. If proof is missing the sequence ends. No arbitrary gestures, media selection, messages or payments. Stop cannot reverse an already dispatched step.

## Component preview

Rendered in a browser from the Home component using simulated Android states before and after Start.

![Home and Ready to talk](buddy-app-sequences.png)
