# Third-party notices

Arrow adapts the live drawing parser, cubic smoothing and stroke timing from
[Freedive](https://github.com/LarryWg/freedive/tree/5eb6c7730e2d2f37c747ce27b9c1dc9cf32da945/src/control/kotlin/dev/freedive)
in `mobile/src/liveInk.ts`. The [MIT license](mobile/modules/arrow-drawing-board/android/src/main/assets/licenses/Freedive-MIT.txt)
ships in Arrow's Android assets. Arrow retains its own identity, illustrations,
authentication and permissions.

| Reference | Revision / license | Use |
| --- | --- | --- |
| [Freedive](https://github.com/LarryWg/freedive/tree/d1e666ce5cb746664aa96237515988d796b8e671) | `d1e666ce5cb746664aa96237515988d796b8e671`, MIT, copyright © 2026 Larry Wang ([license](https://github.com/LarryWg/freedive/blob/d1e666ce5cb746664aa96237515988d796b8e671/LICENSE)) | Guide scope, freshness, deterministic matching, local task state, placement and communication lifecycle ideas. |
| [Agentic Product Starter](https://github.com/erumkatzwan/agentic-product-starter) | MIT, copyright © 2026 Erum Awan ([license](https://github.com/erumkatzwan/agentic-product-starter/blob/main/LICENSE)) | Dependency-aware work lanes and regression testing ideas; no setup scripts or backend adopted. |
| [Google ML Kit Prompt API](https://developers.google.com/ml-kit/genai/prompt/android/get-started) | Optional `com.google.mlkit:genai-prompt:1.0.0` with [ML Kit terms](https://developers.google.com/ml-kit/terms); not MIT | Contract for Gemini Nano on compatible Android AICore devices. The default pipeline does not include this dependency. Android supplies the model; no model weights are shipped. |

Existing runtime dependencies (Expo, React Native, Google ML Kit OCR and
other recorded dependencies) retain their own licenses and notices. Model
provider APIs are separate services with their own terms and access
requirements. See lockfiles/Gradle for package versions and
[provenance](docs/PROVENANCE.md) for earlier reference repositories.

## Expanded Android revision

- Freedive Control/Agent/Planner source at the pinned revision above informed
  state boundaries and target matching. Arrow's native fixture, state machine
  and controls are independent implementations. The drawing adaptation is
  described above.
- Droidrun's [Mobilerun Portal](https://github.com/droidrun/mobilerun-portal)
  hierarchy design and [droidrun](https://github.com/droidrun/droidrun), plus
  [Poki](https://github.com/JosssphZhou/poki), are references only. This branch
  does not incorporate, bundle or require any of those runtime packages.
- Optional live voice invokes Android's installed WebView/WebRTC implementation
  and the [official OpenAI Realtime API](https://platform.openai.com/docs/guides/realtime-webrtc).
  It does not bundle a Chromium binary or OpenAI SDK/authentication code.
- The emulator job downloads a version-pinned checksum-verified binary from
  the [Maestro project](https://github.com/mobile-dev-inc/Maestro). Emulator,
  Maestro and fixture instrumentation are development/test tools and are
  not dependencies of the two distributable ARM64 APKs.

## Freedive drawing license

MIT License

Copyright (c) 2026 Larry Wang

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## Android assistant architecture references

- [Freedive](https://github.com/LarryWg/freedive) (MIT): reviewed bounded
  workflow state, verification and front-end status patterns; existing Live Ink
  attribution above still applies. No background wake runtime was copied.
- [Mobilerun Portal](https://github.com/droidrun/mobilerun-portal)
  (AGPL-3.0-or-later): reviewed visible observation and lifecycle concepts.
  No source reused.
- [Skydive iOS](https://github.com/JuanQuenga/skydive-ios)
  (Apache-2.0 source, separate artwork notices): reviewed the status pill and
  voice separation patterns. No source or artwork reused.
- [Poki](https://github.com/JosssphZhou/poki) (AGPL): reviewed separation of
  planning from platform execution. No source reused.
- [Bob](https://github.com/Bndrwe/bob) (MIT): a 3D modelling reference rather
  than a phone-control runtime; no source reused.
- The icon test corpus is rendered from the runner's installed Adwaita theme
  at test time. Those icon assets are not shipped in Arrow. The acoustic suite
  generates test-only synthetic speech with the runner's FFmpeg/Flite build;
  test audio is not stored or distributed by the app.

## Android assistant continuation

See [the design-only reference audit](docs/reference-integration.md). No new
third-party source or assets were bundled in this continuation.

## Buddy screen help

[Freedive cb670de](https://github.com/LarryWg/freedive/tree/cb670de257fc8ce84e62dd7118159d6c2af85426)
by Larry Wang, copyright © 2026, MIT. Arrow adapts the field and label filters
from `src/assistant/kotlin/dev/freedive/GuideLabels.kt`, the targeted command
parser from `src/main/kotlin/dev/freedive/GuideMarks.kt` and the path geometry
and animation in `src/main/kotlin/dev/freedive/GuideInk.kt`. The local files are
`AgentGuideLabels.kt` and `AgentGuideInk.kt`. Arrow omits practice drawings and
uses a round pen tip. The full MIT notice ships in the Android assets linked above.

## Voice Buddy references

Source review for the voice capsule. License texts and the upstream ClosePaw
notice are included in `mobile/modules/arrow-phone-guide/android/src/main/assets/licenses/voice-*`.

- [Freedive](https://github.com/LarryWg/freedive/tree/cb670de257fc8ce84e62dd7118159d6c2af85426), MIT, © 2026 Larry Wang. BuddySession adapts the main-thread bounded stage approach in src/control/kotlin/dev/freedive/FollowUpVoice.kt to session IDs and stale-turn rejection.
- [ClosePaw](https://github.com/imoonkey/closepaw/tree/75dae26), Apache-2.0, © 2026 ClosePaw Authors. Reviewed VoiceInputController.kt and adapted its distinction between successful signals and failed starts. Arrow never promotes partial speech to a command.
- [TryWani](https://github.com/TryWani/trywani/tree/8699544), MIT, © 2026 The Wani contributors. Reviewed BargeIn.kt for echo handling. Arrow separates capture from playback.
- [OpenClicky](https://github.com/prasanthsasikumar/openclicky/tree/3893bf7), MIT, © 2026 Prasanth Sasikumar and OpenClicky contributors. Reviewed linux/openclicky_linux/island.py for compact status and stop affordances. No artwork or audio imported.
