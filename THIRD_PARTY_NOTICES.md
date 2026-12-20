# Third-party notices

Arrow keeps its own name, branding and repository license. No Freedive or
Agentic Product Starter source, assets, character, authentication code or
shell commands are distributed by this update. They were read as architecture
references only. Their original copyright/license notices are in the linked
repositories; if code is later copied or adapted, its license text and
copyright notices must accompany that code.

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
  and UI are independent implementations. No Freedive code or copyright
  notices were removed from an adapted file; none was copied into this tree.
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
