# On-device Gemini Nano: optional Android adapter

The optional `arrowEnableGeminiNano` native build uses Google's published
[ML Kit Prompt API 1.0.0](https://developers.google.com/ml-kit/genai/prompt/android/get-started).
It requires Android API 26+ and a compatible device on which AICore already has
an available model. Other Arrow features such as Phone Guide retain their
existing Android version requirements. The base APK keeps its API-24 minimum
and contains an explicit adapter-disabled stub rather than ML Kit Prompt.
Settings, model availability, and OS support vary; no model is bundled.

Android users can open **This Phone → Skills → On-device text** and explicitly
check readiness. Only status `available` enables submission. The app does not
start a model download, access screenshots, send data to Arrow's HTTP relay,
fall back to a cloud model, or execute device actions based on the answer.
Model output is bounded, scoped to one foreground request and cleared when
leaving the panel or backgrounding the app. Stop cancels the local job; if a
partial answer is visible it is not marked complete. This feature does not
send raw microphone audio or reuse conversation history.

Google's ML Kit AAR declares an AICore service binding permission and a
package-visibility query only in the opt-in build. Android and the ML Kit
SDK may manage their own models, service state and diagnostic data under
Google's terms. Arrow doesn't control that system behavior.

With the same application ID and test signer, these builds are alternative
installations, not side-by-side apps. The optional Gradle switches are
`-ParrowEnableGeminiNano=true -Pandroid.minSdkVersion=26`. See CI workflow
for verification; the manual workflow input is not available until the workflow is registered on the default branch. No default-branch change is assumed. The adapter is an official SDK integration, not evidence
that a real phone ran Gemini Nano; physically verify readiness, cancellation
and output on a compatible device before claiming live performance.

The approved feature-branch push builds and validates both profiles in
separate jobs. No default-branch registration is needed for that push.
