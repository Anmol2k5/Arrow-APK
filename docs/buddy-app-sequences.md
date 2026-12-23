# Buddy app sequences · Android 13+ Overlay

Enable Phone Agent in Accessibility. In Arrow turn on **Verify launches and searches locally** before starting Buddy. Start Buddy, tap its face and wait for speech readiness. Each sequence requires one explicit review. Tap the plan caption to run it, the face to cancel or Stop to end the session.

Try these local commands with the relevant applications installed.

- Open Chrome then open Maps
- Chrome kholo phir Maps par Delhi search karo
- Search YouTube for jazz then search Spotify for jazz

For a model draft, configure a chat relay. In Chat open **Plan across apps**, type a public goal naming the apps in English and tap **Create AI plan**. The relay receives the goal and planning instructions. Review the returned steps, choose **Review on Buddy**, then check the floating preview. No screen content goes to the model. Voice sequences use local parsing, not the AI relay.

Each plan has two or three different apps selected from YouTube, Maps, Chrome and Spotify. A query can be up to 38 characters. Android must resolve each app before approval and again at launch. Launch verification means a stable matching foreground window. YouTube search requires a matching query and visible result evidence. Maps and Spotify check matching search fields and result lists locally on two consecutive observations. Chrome searches can only end a plan and report that results need checking. App versions, verified links, keyboards or sign-in dialogs can prevent verification.

If a window changes or verification stalls, Buddy asks you to return to the expected app and checks again within a 12-second step limit. No automatic repeat dispatch. If proof is missing the sequence ends. No arbitrary gestures, media selection, messages or payments. Stop cannot reverse an already dispatched step.

## Component preview

Rendered in a browser from the Home and review components using simulated Android state and a sample two-step model response.

![Home and plan review](buddy-app-sequences.png)
